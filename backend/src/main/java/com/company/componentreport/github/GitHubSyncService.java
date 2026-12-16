package com.company.componentreport.github;

import com.company.componentreport.config.AppProperties;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Refreshes the component catalog from GitHub: which components exist, in which repos,
 * with their type, format and dates. Components that vanish from every repo are marked deleted.
 */
@Service
public class GitHubSyncService {

    private static final Logger log = LoggerFactory.getLogger(GitHubSyncService.class);

    private final AppProperties.GitHub config;
    private final GitHubClient github;
    private final JdbcClient db;
    private final TransactionTemplate tx;

    public GitHubSyncService(AppProperties properties, GitHubClient github, JdbcClient db, TransactionTemplate tx) {
        this.config = properties.github();
        this.github = github;
        this.db = db;
        this.tx = tx;
    }

    private record SyncedRepo(GitHubClient.RepoInfo info, List<ComponentDeclaration> components) {}

    /** @param stopRequested checked between repositories so a scan can be stopped. */
    public void sync(BooleanSupplier stopRequested) throws IOException, InterruptedException {
        if (config.repositories() == null || config.repositories().isEmpty()) {
            log.warn("No GitHub repositories configured (GITHUB_REPOSITORIES); skipping the catalog sync");
            return;
        }
        List<SyncedRepo> synced = new ArrayList<>();
        for (String fullName : config.repositories()) {
            if (stopRequested.getAsBoolean()) {
                return;
            }
            GitHubClient.RepoInfo info = github.repoInfo(fullName.trim());
            List<ComponentDeclaration> declared =
                    ComponentExtractor.extract(info.fullName(), github.readSourceFiles(info.fullName(), info.headSha()));
            synced.add(new SyncedRepo(info, withDates(info, declared)));
            log.info("Read {} components from {}", declared.size(), info.fullName());
        }
        tx.executeWithoutResult(status -> save(synced));
    }

    /** Looks up created/updated dates, reusing stored ones when the repo hasn't changed since the last sync. */
    private List<ComponentDeclaration> withDates(GitHubClient.RepoInfo info, List<ComponentDeclaration> declared)
            throws IOException, InterruptedException {
        String lastSha = db.sql("select last_synced_sha from source_repository where full_name = ?")
                .param(info.fullName()).query(String.class).optional().orElse(null);
        Map<String, OffsetDateTime[]> stored = new HashMap<>();
        if (info.headSha().equals(lastSha)) {
            db.sql("""
                    select c.component_key, c.created_at, c.updated_at
                      from component c
                      join component_repository cr on cr.component_id = c.id
                      join source_repository r on r.id = cr.repository_id
                     where r.full_name = ?""")
                    .param(info.fullName())
                    .query((rs, i) -> stored.put(rs.getString(1), new OffsetDateTime[] {
                            rs.getObject(2, OffsetDateTime.class), rs.getObject(3, OffsetDateTime.class)}))
                    .list();
        }
        List<ComponentDeclaration> result = new ArrayList<>();
        for (ComponentDeclaration d : declared) {
            OffsetDateTime[] dates = stored.get(d.componentKey());
            if (dates == null || dates[1] == null) {
                dates = github.folderDates(info.fullName(), d.folder());
            }
            result.add(d.withDates(dates[0], dates[1]));
        }
        return result;
    }

    private void save(List<SyncedRepo> synced) {
        // Merge declarations of the same componentId across repos; the first repo in the list wins for metadata.
        Map<String, ComponentDeclaration> byKey = new LinkedHashMap<>();
        Map<String, OffsetDateTime[]> datesByKey = new HashMap<>();
        for (SyncedRepo repo : synced) {
            for (ComponentDeclaration d : repo.components()) {
                byKey.putIfAbsent(d.componentKey(), d);
                datesByKey.merge(d.componentKey(), new OffsetDateTime[] {d.createdAt(), d.updatedAt()},
                        (a, b) -> new OffsetDateTime[] {earliest(a[0], b[0]), latest(a[1], b[1])});
            }
        }

        Map<String, Long> componentIds = new HashMap<>();
        for (ComponentDeclaration d : byKey.values()) {
            OffsetDateTime[] dates = datesByKey.get(d.componentKey());
            Long id = db.sql("""
                    insert into component (component_key, name, description, component_type, component_format,
                                           created_at, updated_at, deleted_at)
                    values (:key, :name, :description, :type, :format, :created, :updated, null)
                    on conflict (component_key) do update set
                        name = excluded.name, description = excluded.description,
                        component_type = excluded.component_type, component_format = excluded.component_format,
                        created_at = excluded.created_at, updated_at = excluded.updated_at, deleted_at = null
                    returning id""")
                    .param("key", d.componentKey())
                    .param("name", d.name())
                    .param("description", d.description())
                    .param("type", d.componentType())
                    .param("format", d.componentFormat())
                    .param("created", ts(dates[0]))
                    .param("updated", ts(dates[1]))
                    .query(Long.class).single();
            componentIds.put(d.componentKey(), id);
        }

        for (SyncedRepo repo : synced) {
            GitHubClient.RepoInfo info = repo.info();
            Long repoId = db.sql("""
                    insert into source_repository (full_name, url, default_branch, last_synced_sha, last_synced_at)
                    values (?, ?, ?, ?, now())
                    on conflict (full_name) do update set url = excluded.url, default_branch = excluded.default_branch,
                        last_synced_sha = excluded.last_synced_sha, last_synced_at = now()
                    returning id""")
                    .params(info.fullName(), info.url(), info.defaultBranch(), info.headSha())
                    .query(Long.class).single();
            db.sql("delete from component_repository where repository_id = ?").param(repoId).update();
            for (ComponentDeclaration d : repo.components()) {
                db.sql("""
                        insert into component_repository (component_id, repository_id, path_in_repo)
                        values (?, ?, ?) on conflict do nothing""")
                        .params(componentIds.get(d.componentKey()), repoId, d.folder())
                        .update();
            }
        }

        // Repos removed from the configuration no longer count.
        db.sql("delete from component_repository where repository_id in "
                        + "(select id from source_repository where full_name not in (:names))")
                .param("names", synced.stream().map(r -> r.info().fullName()).toList())
                .update();

        // Gone from every repo: keep the history, drop out of totals.
        int deleted = db.sql("""
                update component set deleted_at = now()
                 where deleted_at is null
                   and not exists (select 1 from component_repository cr where cr.component_id = component.id)""")
                .update();
        if (deleted > 0) {
            log.info("Marked {} components as deleted", deleted);
        }
    }

    private static Timestamp ts(OffsetDateTime value) {
        return value == null ? null : Timestamp.from(value.toInstant());
    }

    private static OffsetDateTime earliest(OffsetDateTime a, OffsetDateTime b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isBefore(b) ? a : b;
    }

    private static OffsetDateTime latest(OffsetDateTime a, OffsetDateTime b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }
}
