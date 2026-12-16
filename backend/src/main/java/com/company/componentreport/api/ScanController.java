package com.company.componentreport.api;

import static com.company.componentreport.support.Csv.col;

import com.company.componentreport.config.CurrentUser;
import com.company.componentreport.scan.ScanService;
import com.company.componentreport.support.Csv;
import com.company.componentreport.support.Rows;
import com.company.componentreport.support.Sorts;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Scan history page: past scans, the running one, and the Run and Stop buttons. */
@RestController
@RequestMapping("/api/scans")
public class ScanController {

    private static final String COLUMNS = """
            id, trigger, started_by as "startedBy", started_at as "startedAt", finished_at as "finishedAt",
            extract(epoch from (coalesce(finished_at, now()) - started_at))::int as "durationSeconds",
            status, stop_requested as "stopRequested", pages_total as "pagesTotal",
            pages_scanned as "pagesScanned", error, environment""";

    private final JdbcClient db;
    private final ScanService scans;

    public ScanController(JdbcClient db, ScanService scans) {
        this.db = db;
        this.scans = scans;
    }

    @GetMapping
    public ResponseEntity<?> history(@RequestParam(required = false) Integer page,
                                     @RequestParam(required = false) Integer size,
                                     @RequestParam(required = false) String output) {
        String sql = "select " + COLUMNS + ", count(*) over () as \"_total\" from scan_run order by started_at desc";
        if ("csv".equals(output)) {
            return Csv.download("scan-history", List.of(col("Started", "startedAt"), col("Trigger", "trigger"),
                    col("Started by", "startedBy"), col("Duration (s)", "durationSeconds"),
                    col("Pages scanned", "pagesScanned"), col("Pages total", "pagesTotal"),
                    col("Status", "status"), col("Error", "error")), db.sql(sql).query().listOfRows());
        }
        int p = Sorts.page(page);
        int s = Sorts.size(size);
        return ResponseEntity.ok(Rows.paged(db.sql(sql + " limit ? offset ?").params(s, p * s).query().listOfRows(), p, s));
    }

    /** The running scan (with progress) and when data was last refreshed. Polled by the browser. */
    @GetMapping("/current")
    public Map<String, Object> current() {
        Map<String, Object> result = new LinkedHashMap<>();
        Long running = scans.runningScanId();
        result.put("running", running == null ? null : Rows.clean(
                db.sql("select " + COLUMNS + " from scan_run where id = ?").param(running).query().listOfRows())
                .stream().findFirst().orElse(null));
        result.put("lastScan", Rows.clean(db.sql("select " + COLUMNS
                        + " from scan_run where status <> 'running' order by started_at desc limit 1")
                .query().listOfRows()).stream().findFirst().orElse(null));
        result.put("lastSuccessAt", Rows.instant(db.sql(
                "select max(finished_at) from scan_run where status = 'succeeded'").query().singleValue()));
        return result;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> run() {
        long id = scans.start("manual", CurrentUser.label());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(Map.of("id", id));
    }

    @PostMapping("/{id}/stop")
    public ResponseEntity<Map<String, Object>> stop(@PathVariable long id) {
        if (!scans.stop(id)) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "That scan is not running"));
        }
        return ResponseEntity.accepted().body(Map.of("id", id));
    }
}
