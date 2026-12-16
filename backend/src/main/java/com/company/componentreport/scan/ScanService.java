package com.company.componentreport.scan;

import com.company.componentreport.aem.AemClient;
import com.company.componentreport.aem.PageContent;
import com.company.componentreport.config.AppProperties;
import com.company.componentreport.github.GitHubSyncService;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Runs scans: GitHub catalog sync, then a read of every AEM page, then one database write.
 * Only one scan runs at a time; a trigger that arrives meanwhile waits (at most one waiting).
 */
@Service
public class ScanService {

    private static final Logger log = LoggerFactory.getLogger(ScanService.class);

    private final AppProperties properties;
    private final GitHubSyncService gitHubSync;
    private final AemClient aem;
    private final ScanWriter writer;
    private final JdbcClient db;

    private final ExecutorService runner = Executors.newSingleThreadExecutor(r -> new Thread(r, "scan-runner"));
    private final ScheduledExecutorService debouncer = Executors.newSingleThreadScheduledExecutor();

    private Long runningScanId;
    private volatile boolean stopRequested;
    private String queuedTrigger;
    private ScheduledFuture<?> pendingPush;

    public ScanService(AppProperties properties, GitHubSyncService gitHubSync, AemClient aem, ScanWriter writer,
                       JdbcClient db) {
        this.properties = properties;
        this.gitHubSync = gitHubSync;
        this.aem = aem;
        this.writer = writer;
        this.db = db;
    }

    /** A scan that was running when the app stopped can never finish; record that. */
    @EventListener(ApplicationReadyEvent.class)
    public void markInterruptedScans() {
        db.sql("""
                update scan_run set status = 'failed', finished_at = now(),
                       error = 'The app restarted while this scan was running'
                 where status = 'running'""").update();
    }

    /** Starts a scan now. Manual runs are refused while another scan runs; others wait their turn. */
    public synchronized long start(String trigger, String startedBy) {
        if (runningScanId != null) {
            if ("manual".equals(trigger)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A scan is already running");
            }
            queuedTrigger = trigger;
            return runningScanId;
        }
        long id = db.sql("""
                insert into scan_run (environment, trigger, started_by, status)
                values (?, ?, ?, 'running') returning id""")
                .params(aem.environment(), trigger, startedBy)
                .query(Long.class).single();
        runningScanId = id;
        stopRequested = false;
        runner.submit(() -> run(id));
        return id;
    }

    /** GitHub pushes arrive in bursts; wait a little and run one scan for all of them. */
    public synchronized void requestPushScan() {
        if (pendingPush != null && !pendingPush.isDone()) {
            return;
        }
        pendingPush = debouncer.schedule(() -> start("push", "GitHub"),
                properties.scan().pushDebounceSeconds(), TimeUnit.SECONDS);
    }

    @Scheduled(cron = "${app.scan.nightly-cron}", zone = "${app.scan.time-zone}")
    public void nightly() {
        if (properties.scan().nightlyEnabled()) {
            start("nightly", "Nightly schedule");
        }
    }

    public synchronized boolean stop(long scanRunId) {
        if (runningScanId == null || runningScanId != scanRunId) {
            return false;
        }
        stopRequested = true;
        db.sql("update scan_run set stop_requested = true where id = ?").param(scanRunId).update();
        return true;
    }

    public synchronized Long runningScanId() {
        return runningScanId;
    }

    private void run(long scanRunId) {
        try {
            gitHubSync.sync(() -> stopRequested);
            checkStop();

            List<String> pagePaths = aem.listPages();
            db.sql("update scan_run set pages_total = ? where id = ?").params(pagePaths.size(), scanRunId).update();
            List<PageContent> pages = readPages(scanRunId, pagePaths);
            checkStop();

            writer.save(scanRunId, aem.environment(), pages);
            finish(scanRunId, "succeeded", null);
            log.info("Scan {} finished: {} pages", scanRunId, pages.size());
        } catch (StopRequested e) {
            finish(scanRunId, "stopped", null);
            log.info("Scan {} stopped", scanRunId);
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.error("Scan {} failed", scanRunId, e);
            finish(scanRunId, "failed", e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        } finally {
            startQueued();
        }
    }

    private List<PageContent> readPages(long scanRunId, List<String> paths) throws Exception {
        int parallel = Math.max(1, properties.aem().parallelRequests());
        ExecutorService pool = Executors.newFixedThreadPool(parallel);
        try {
            CompletionService<PageContent> completion = new ExecutorCompletionService<>(pool);
            List<Future<PageContent>> futures = new ArrayList<>();
            for (String path : paths) {
                futures.add(completion.submit(() -> stopRequested ? null : aem.readPage(path)));
            }
            List<PageContent> pages = new ArrayList<>(paths.size());
            for (int done = 1; done <= paths.size(); done++) {
                PageContent page = completion.take().get(); // rethrows the first page error
                if (page != null) {
                    pages.add(page);
                }
                if (done % 10 == 0 || done == paths.size()) {
                    db.sql("update scan_run set pages_scanned = ? where id = ?").params(done, scanRunId).update();
                }
                checkStop();
            }
            return pages;
        } finally {
            pool.shutdownNow();
        }
    }

    private void checkStop() {
        if (stopRequested) {
            throw new StopRequested();
        }
    }

    private void finish(long scanRunId, String status, String error) {
        db.sql("update scan_run set status = ?, error = ?, finished_at = now() where id = ?")
                .params(status, error, scanRunId).update();
    }

    private synchronized void startQueued() {
        runningScanId = null;
        if (queuedTrigger != null) {
            String trigger = queuedTrigger;
            queuedTrigger = null;
            start(trigger, "Queued " + trigger + " trigger");
        }
    }

    @PreDestroy
    void shutdown() {
        stopRequested = true;
        runner.shutdownNow();
        debouncer.shutdownNow();
    }

    private static final class StopRequested extends RuntimeException {
        StopRequested() {
            super("Stopped by a user", null, false, false);
        }
    }
}
