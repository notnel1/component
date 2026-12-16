package com.company.componentreport.scan;

import com.company.componentreport.aem.PageContent;
import com.company.componentreport.aem.UsageCalculator;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saves the result of a finished scan in one transaction, so the dashboard either shows the
 * previous scan or this one, never half of each.
 */
@Component
public class ScanWriter {

    private final JdbcClient db;
    private final JdbcTemplate jdbc;

    public ScanWriter(JdbcClient db, JdbcTemplate jdbc) {
        this.db = db;
        this.jdbc = jdbc;
    }

    @Transactional
    public void save(long scanRunId, String environment, List<PageContent> pages) {
        Map<String, Long> componentIds = new HashMap<>();
        db.sql("select component_key, id from component where deleted_at is null")
                .query((rs, i) -> componentIds.put(rs.getString(1), rs.getLong(2)))
                .list();

        List<Object[]> usageRows = new ArrayList<>();
        List<Object[]> nestingRows = new ArrayList<>();
        Map<String, int[]> unmatched = new HashMap<>(); // key -> [instances, pages]

        for (PageContent page : pages) {
            long pageId = db.sql("""
                    insert into page (environment, aem_path, kind, title, language, status, last_modified,
                                      last_seen_at, is_deleted)
                    values (?, ?, ?, ?, ?, ?, ?, now(), false)
                    on conflict (environment, aem_path) do update set
                        kind = excluded.kind, title = excluded.title, language = excluded.language,
                        status = excluded.status, last_modified = excluded.last_modified,
                        last_seen_at = now(), is_deleted = false
                    returning id""")
                    .params(environment, page.path(), page.kind(), page.title(), page.language(), page.status(),
                            page.lastModified() == null ? null : Timestamp.from(page.lastModified().toInstant()))
                    .query(Long.class).single();

            UsageCalculator.PageUsage usage = UsageCalculator.calculate(page.instances(), componentIds.keySet());
            usage.instancesByComponent().forEach((key, count) ->
                    usageRows.add(new Object[] {pageId, componentIds.get(key), count, scanRunId}));
            usage.nesting().forEach((n, count) -> nestingRows.add(new Object[] {
                    pageId, componentIds.get(n.parentKey()), componentIds.get(n.childKey()), n.ancestorPath(), count}));
            usage.unmatched().forEach((key, count) -> {
                int[] totals = unmatched.computeIfAbsent(key, k -> new int[2]);
                totals[0] += count;
                totals[1] += 1;
            });
        }

        // Pages not seen in this scan were deleted in AEM. now() is the same for the whole transaction.
        db.sql("update page set is_deleted = true where environment = ? and last_seen_at < now()")
                .param(environment).update();

        db.sql("delete from page_component_usage where page_id in (select id from page where environment = ?)")
                .param(environment).update();
        db.sql("delete from component_nesting where page_id in (select id from page where environment = ?)")
                .param(environment).update();

        jdbc.batchUpdate("insert into page_component_usage (page_id, component_id, instance_count, scan_run_id) "
                + "values (?, ?, ?, ?)", usageRows);
        jdbc.batchUpdate("insert into component_nesting (page_id, parent_component_id, child_component_id, "
                + "ancestor_path, instance_count) values (?, ?, ?, ?, ?)", nestingRows);

        db.sql("delete from unmatched_component_id").update();
        List<Object[]> unmatchedRows = new ArrayList<>();
        unmatched.forEach((key, totals) -> unmatchedRows.add(new Object[] {key, totals[0], totals[1]}));
        jdbc.batchUpdate("insert into unmatched_component_id (component_key, instance_count, page_count, last_seen_at) "
                + "values (?, ?, ?, now())", unmatchedRows);

        // One snapshot row per active component, zero usage included, for the trend graph.
        db.sql("""
                insert into component_snapshot (scan_run_id, scanned_at, component_id, page_count, instance_count,
                                                product_team_count)
                select :scanRunId, now(), c.id,
                       count(distinct u.page_id),
                       coalesce(sum(u.instance_count), 0),
                       count(distinct pt.product_team_id)
                  from component c
                  left join page_component_usage u on u.component_id = c.id
                  left join page_team pt on pt.page_id = u.page_id
                 where c.deleted_at is null
                 group by c.id""")
                .param("scanRunId", scanRunId)
                .update();
    }
}
