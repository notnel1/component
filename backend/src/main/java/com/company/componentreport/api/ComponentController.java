package com.company.componentreport.api;

import static com.company.componentreport.support.Csv.col;

import com.company.componentreport.config.AppProperties;
import com.company.componentreport.support.Csv;
import com.company.componentreport.support.Rows;
import com.company.componentreport.support.Sorts;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Dashboard and component detail data. Every list also downloads as CSV with format=csv. */
@RestController
@RequestMapping("/api")
public class ComponentController {

    /** Current usage per component, limited to live pages in the chosen environment (all when env is empty). */
    private static final String USAGE_CTE = """
            with usage as (
              select u.component_id, sum(u.instance_count) as instances, count(*) as pages
                from page_component_usage u
                join page p on p.id = u.page_id
               where not p.is_deleted and (cast(:env as text) is null or p.environment = :env)
               group by u.component_id
            )
            """;

    private static final String REPOS = """
            coalesce((select string_agg(r.full_name, ', ' order by r.full_name)
                        from component_repository cr join source_repository r on r.id = cr.repository_id
                       where cr.component_id = c.id), '')""";

    private static final Map<String, String> DASHBOARD_SORTS = Map.of(
            "name", "lower(c.name)",
            "repositories", "\"repositories\"",
            "type", "c.component_type",
            "format", "c.component_format",
            "lastModified", "c.updated_at",
            "count", "coalesce(usage.instances, 0)");

    private final JdbcClient db;
    private final AppProperties properties;

    public ComponentController(JdbcClient db, AppProperties properties) {
        this.db = db;
        this.properties = properties;
    }

    // ---------- Dashboard ----------

    @GetMapping("/components")
    public ResponseEntity<?> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<String> repo,
            @RequestParam(required = false) List<String> type,
            @RequestParam(required = false) List<String> format,
            @RequestParam(required = false) String usage,
            @RequestParam(defaultValue = "false") boolean deleted,
            @RequestParam(required = false) String env,
            @RequestParam(defaultValue = "count") String sort,
            @RequestParam(defaultValue = "desc") String dir,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String output) {
        Map<String, Object> params = new HashMap<>();
        params.put("env", blankToNull(env));
        StringBuilder sql = new StringBuilder(USAGE_CTE).append("""
                select c.component_key as "key", c.name, c.component_type as "type", c.component_format as "format",
                       c.updated_at as "lastModified", c.deleted_at as "deletedAt",
                       coalesce(usage.instances, 0) as "count", coalesce(usage.pages, 0) as "pages",
                """).append(REPOS).append("""
                 as "repositories",
                       count(*) over () as "_total"
                  from component c
                  left join usage on usage.component_id = c.id
                 where""").append(" ").append(deleted ? "c.deleted_at is not null" : "c.deleted_at is null");
        if (q != null && !q.isBlank()) {
            sql.append(" and (c.name ilike :q or c.component_key ilike :q)");
            params.put("q", "%" + q.trim() + "%");
        }
        if (repo != null && !repo.isEmpty()) {
            sql.append("""
                     and exists (select 1 from component_repository cr join source_repository r on r.id = cr.repository_id
                                  where cr.component_id = c.id and r.full_name in (:repos))""");
            params.put("repos", repo);
        }
        if (type != null && !type.isEmpty()) {
            sql.append(" and c.component_type in (:types)");
            params.put("types", type);
        }
        if (format != null && !format.isEmpty()) {
            sql.append(" and c.component_format in (:formats)");
            params.put("formats", format);
        }
        if ("used".equals(usage)) {
            sql.append(" and coalesce(usage.instances, 0) > 0");
        } else if ("unused".equals(usage)) {
            sql.append(" and coalesce(usage.instances, 0) = 0");
        }
        sql.append(Sorts.orderBy(sort, dir, DASHBOARD_SORTS, "count")).append(", lower(c.name) asc");

        if ("csv".equals(output)) {
            List<Map<String, Object>> rows = db.sql(sql.toString()).params(params).query().listOfRows();
            return Csv.download("components", List.of(
                    col("Component", "name"), col("Component ID", "key"), col("Repositories", "repositories"),
                    col("Type", "type"), col("Format", "format"), col("Last modified", "lastModified"),
                    col("Pages", "pages"), col("Instances", "count")), rows);
        }
        int p = Sorts.page(page);
        int s = Sorts.size(size);
        sql.append(" limit :limit offset :offset");
        params.put("limit", s);
        params.put("offset", p * s);
        return ResponseEntity.ok(Rows.paged(db.sql(sql.toString()).params(params).query().listOfRows(), p, s));
    }

    /** Up to 10 components matching what the user typed, most used first. */
    @GetMapping("/components/suggest")
    public List<Map<String, Object>> suggest(@RequestParam String q, @RequestParam(required = false) String env) {
        if (q.trim().length() < 3) {
            return List.of();
        }
        String sql = USAGE_CTE + """
                select c.component_key as "key", c.name, c.component_type as "type",
                       coalesce(usage.instances, 0) as "count"
                  from component c
                  left join usage on usage.component_id = c.id
                 where c.deleted_at is null and (c.name ilike :q or c.component_key ilike :q)
                 order by coalesce(usage.instances, 0) desc, lower(c.name)
                 limit 10""";
        return Rows.clean(db.sql(sql).param("env", blankToNull(env)).param("q", "%" + q.trim() + "%")
                .query().listOfRows());
    }

    /** The Analytic Summary sidebar. */
    @GetMapping("/summary")
    public Map<String, Object> summary(@RequestParam(required = false) String env) {
        String sql = USAGE_CTE + """
                select count(*) as "total",
                       count(*) filter (where coalesce(usage.instances, 0) > 0) as "used",
                       count(*) filter (where coalesce(usage.instances, 0) = 0) as "unused",
                       coalesce(sum(usage.instances), 0) as "instances"
                  from component c
                  left join usage on usage.component_id = c.id
                 where c.deleted_at is null""";
        return Rows.clean(List.of(db.sql(sql).param("env", blankToNull(env)).query().singleRow())).getFirst();
    }

    @GetMapping("/filters")
    public Map<String, Object> filters() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("repositories", db.sql("""
                select distinct r.full_name from source_repository r
                  join component_repository cr on cr.repository_id = r.id order by 1""").query(String.class).list());
        result.put("types", db.sql("""
                select distinct component_type from component
                 where deleted_at is null and component_type is not null order by 1""").query(String.class).list());
        result.put("formats", db.sql("""
                select distinct component_format from component
                 where deleted_at is null and component_format is not null order by 1""").query(String.class).list());
        result.put("environments", db.sql("select distinct environment from page order by 1").query(String.class).list());
        return result;
    }

    // ---------- Component detail ----------

    /** Section 1, plus the parent chains for the breadcrumb. */
    @GetMapping("/components/{key}")
    public Map<String, Object> detail(@PathVariable String key) {
        Map<String, Object> component = component(key);
        long id = ((Number) component.remove("id")).longValue();

        component.put("repositories", Rows.clean(db.sql("""
                select r.full_name as "name",
                       r.url || '/tree/' || coalesce(r.default_branch, 'main') || '/' || cr.path_in_repo as "url",
                       cr.path_in_repo as "path"
                  from component_repository cr join source_repository r on r.id = cr.repository_id
                 where cr.component_id = ? order by r.full_name""").param(id).query().listOfRows()));

        // Breadcrumb: every chain of parents this component sits under, most common first.
        List<Map<String, Object>> chains = db.sql("""
                select n.ancestor_path as "path", sum(n.instance_count) as "instances"
                  from component_nesting n join page p on p.id = n.page_id
                 where n.child_component_id = ? and not p.is_deleted
                 group by n.ancestor_path order by 2 desc, 1""").param(id).query().listOfRows();
        List<String> keys = chains.stream()
                .flatMap(c -> Arrays.stream(((String) c.get("path")).split(">"))).distinct().toList();
        Map<String, String> names = new HashMap<>();
        if (!keys.isEmpty()) {
            db.sql("select component_key, name from component where component_key in (:keys)").param("keys", keys)
                    .query((rs, i) -> names.put(rs.getString(1), rs.getString(2))).list();
        }
        List<Map<String, Object>> breadcrumbs = new ArrayList<>();
        for (Map<String, Object> chain : chains) {
            List<Map<String, String>> parts = new ArrayList<>();
            for (String k : ((String) chain.get("path")).split(">")) {
                parts.add(Map.of("key", k, "name", names.getOrDefault(k, k)));
            }
            breadcrumbs.add(Map.of("components", parts, "instances", chain.get("instances")));
        }
        component.put("parentChains", breadcrumbs);
        return component;
    }

    /** Sidebar: Analytics summary. */
    @GetMapping("/components/{key}/stats")
    public Map<String, Object> stats(@PathVariable String key, @RequestParam(required = false) String env) {
        long id = componentId(key);
        return Rows.clean(List.of(db.sql("""
                select coalesce(sum(u.instance_count), 0) as "instances",
                       count(distinct u.page_id) as "pages",
                       count(distinct pt.product_team_id) as "products",
                       (select count(distinct n.parent_component_id)
                          from component_nesting n join page p2 on p2.id = n.page_id
                         where n.child_component_id = :id and not p2.is_deleted
                           and (cast(:env as text) is null or p2.environment = :env)) as "parents"
                  from page_component_usage u
                  join page p on p.id = u.page_id
                  left join page_team pt on pt.page_id = p.id
                 where u.component_id = :id and not p.is_deleted
                   and (cast(:env as text) is null or p.environment = :env)""")
                .param("id", id).param("env", blankToNull(env)).query().singleRow())).getFirst();
    }

    /** Section 2: usage over time, from the snapshot taken at each scan. */
    @GetMapping("/components/{key}/trend")
    public ResponseEntity<?> trend(@PathVariable String key, @RequestParam(defaultValue = "6m") String range,
                                   @RequestParam(required = false) String output) {
        long id = componentId(key);
        Instant now = Instant.now();
        Instant since = switch (range) {
            case "1m" -> now.minus(31, ChronoUnit.DAYS);
            case "3m" -> now.minus(92, ChronoUnit.DAYS);
            case "6m" -> now.minus(183, ChronoUnit.DAYS);
            case "1y" -> now.minus(366, ChronoUnit.DAYS);
            case "2y" -> now.minus(731, ChronoUnit.DAYS);
            case "all" -> null;
            default -> throw new IllegalArgumentException("range must be 1m, 3m, 6m, 1y, 2y or all");
        };
        String unit = range.equals("1m") || range.equals("3m") ? "week" : "month";
        List<Map<String, Object>> rows = db.sql("""
                select date_trunc(:unit, s.scanned_at) as "period",
                       (array_agg(s.instance_count order by s.scanned_at desc))[1] as "instances",
                       (array_agg(s.page_count order by s.scanned_at desc))[1] as "pages"
                  from component_snapshot s
                 where s.component_id = :id
                   and (cast(:since as timestamptz) is null or s.scanned_at >= :since)
                 group by 1 order by 1""")
                .param("unit", unit).param("id", id)
                .param("since", since == null ? null : Timestamp.from(since))
                .query().listOfRows();
        if ("csv".equals(output)) {
            return Csv.download(key + "-usage-over-time",
                    List.of(col(unit.equals("week") ? "Week" : "Month", "period"), col("Pages", "pages"),
                            col("Instances", "instances")), rows);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("unit", unit);
        result.put("points", Rows.clean(rows));
        result.put("firstScan", Rows.instant(db.sql("select min(scanned_at) from component_snapshot where component_id = ?")
                .param(id).query(Timestamp.class).optional().orElse(null)));
        return ResponseEntity.ok(result);
    }

    /** Section 3: adoption by product team. */
    @GetMapping("/components/{key}/products")
    public ResponseEntity<?> products(@PathVariable String key, @RequestParam(required = false) String env,
                                      @RequestParam(required = false) String output) {
        long id = componentId(key);
        List<Map<String, Object>> rows = db.sql("""
                select coalesce(t.name, 'Unassigned') as "product",
                       sum(u.instance_count) as "instances", count(*) as "pages"
                  from page_component_usage u
                  join page p on p.id = u.page_id
                  left join page_team pt on pt.page_id = p.id
                  left join product_team t on t.id = pt.product_team_id
                 where u.component_id = :id and not p.is_deleted
                   and (cast(:env as text) is null or p.environment = :env)
                 group by 1 order by 2 desc, 1""")
                .param("id", id).param("env", blankToNull(env)).query().listOfRows();
        if ("csv".equals(output)) {
            return Csv.download(key + "-adoption-by-product",
                    List.of(col("Product", "product"), col("Pages", "pages"), col("Instances", "instances")), rows);
        }
        return ResponseEntity.ok(Rows.clean(rows));
    }

    private static final Map<String, String> PAGE_SORTS = Map.of(
            "name", "lower(coalesce(p.title, p.aem_path))",
            "productTeam", "lower(coalesce(t.name, 'Unassigned'))",
            "environment", "p.environment",
            "language", "p.language",
            "lastModified", "p.last_modified",
            "count", "u.instance_count");

    /** Section 4, pages table. */
    @GetMapping("/components/{key}/pages")
    public ResponseEntity<?> pages(@PathVariable String key, @RequestParam(required = false) String env,
                                   @RequestParam(defaultValue = "count") String sort,
                                   @RequestParam(defaultValue = "desc") String dir,
                                   @RequestParam(required = false) Integer page,
                                   @RequestParam(required = false) Integer size,
                                   @RequestParam(required = false) String output) {
        long id = componentId(key);
        String sql = """
                select coalesce(p.title, p.aem_path) as "name", p.aem_path as "path", p.kind, p.status,
                       coalesce(t.name, 'Unassigned') as "productTeam", p.environment, p.language,
                       p.last_modified as "lastModified", u.instance_count as "count",
                       count(*) over () as "_total"
                  from page_component_usage u
                  join page p on p.id = u.page_id
                  left join page_team pt on pt.page_id = p.id
                  left join product_team t on t.id = pt.product_team_id
                 where u.component_id = :id and not p.is_deleted
                   and (cast(:env as text) is null or p.environment = :env)"""
                + Sorts.orderBy(sort, dir, PAGE_SORTS, "count") + ", p.aem_path";
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("env", blankToNull(env));
        if ("csv".equals(output)) {
            List<Map<String, Object>> rows = withEditorLinks(db.sql(sql).params(params).query().listOfRows());
            return Csv.download(key + "-pages", List.of(col("Page", "name"), col("Path", "path"),
                    col("Kind", "kind"), col("Status", "status"), col("Product team", "productTeam"),
                    col("Environment", "environment"), col("Language", "language"),
                    col("Last modified", "lastModified"), col("Instances", "count"), col("AEM link", "aemUrl")), rows);
        }
        int p = Sorts.page(page);
        int s = Sorts.size(size);
        params.put("limit", s);
        params.put("offset", p * s);
        Rows.Paged result = Rows.paged(db.sql(sql + " limit :limit offset :offset").params(params).query().listOfRows(), p, s);
        return ResponseEntity.ok(new Rows.Paged(withEditorLinks(result.items()), result.total(), p, s));
    }

    /** Section 4, component placement table: components this one sits inside. */
    @GetMapping("/components/{key}/parents")
    public ResponseEntity<?> parents(@PathVariable String key, @RequestParam(required = false) String env,
                                     @RequestParam(required = false) String output) {
        long id = componentId(key);
        List<Map<String, Object>> rows = db.sql("""
                select pc.component_key as "key", pc.name, pc.component_type as "type",
                       coalesce((select string_agg(r.full_name, ', ' order by r.full_name)
                                   from component_repository cr join source_repository r on r.id = cr.repository_id
                                  where cr.component_id = pc.id), '') as "repositories",
                       p.environment, pc.updated_at as "lastModified",
                       sum(n.instance_count) as "instances"
                  from component_nesting n
                  join component pc on pc.id = n.parent_component_id
                  join page p on p.id = n.page_id
                 where n.child_component_id = :id and not p.is_deleted
                   and (cast(:env as text) is null or p.environment = :env)
                 group by pc.id, p.environment
                 order by 7 desc, lower(pc.name)""")
                .param("id", id).param("env", blankToNull(env)).query().listOfRows();
        if ("csv".equals(output)) {
            return Csv.download(key + "-parent-components", List.of(col("Parent component", "name"),
                    col("Repositories", "repositories"), col("Type", "type"), col("Environment", "environment"),
                    col("Last modified", "lastModified"), col("Instances", "instances")), rows);
        }
        return ResponseEntity.ok(Rows.clean(rows));
    }

    /** Sidebar: nested atomic elements, the components that sit inside this one. */
    @GetMapping("/components/{key}/children")
    public ResponseEntity<?> children(@PathVariable String key, @RequestParam(required = false) String env,
                                      @RequestParam(required = false) String output) {
        long id = componentId(key);
        List<Map<String, Object>> rows = db.sql("""
                select cc.component_key as "key", cc.name, cc.component_type as "type",
                       sum(n.instance_count) as "instances", count(distinct n.page_id) as "pages"
                  from component_nesting n
                  join component cc on cc.id = n.child_component_id
                  join page p on p.id = n.page_id
                 where n.parent_component_id = :id and not p.is_deleted
                   and (cast(:env as text) is null or p.environment = :env)
                 group by cc.id
                 order by 4 desc, lower(cc.name)""")
                .param("id", id).param("env", blankToNull(env)).query().listOfRows();
        if ("csv".equals(output)) {
            return Csv.download(key + "-nested-elements", List.of(col("Component", "name"), col("Type", "type"),
                    col("Pages", "pages"), col("Instances", "instances")), rows);
        }
        return ResponseEntity.ok(Rows.clean(rows));
    }

    /** Component ids found in AEM that match nothing in GitHub. */
    @GetMapping("/unmatched")
    public ResponseEntity<?> unmatched(@RequestParam(required = false) String output) {
        List<Map<String, Object>> rows = db.sql("""
                select component_key as "componentId", instance_count as "instances", page_count as "pages",
                       last_seen_at as "lastSeen"
                  from unmatched_component_id order by instance_count desc""").query().listOfRows();
        if ("csv".equals(output)) {
            return Csv.download("unmatched-component-ids", List.of(col("Component ID", "componentId"),
                    col("Pages", "pages"), col("Instances", "instances"), col("Last seen", "lastSeen")), rows);
        }
        return ResponseEntity.ok(Rows.clean(rows));
    }

    // ---------- helpers ----------

    private Map<String, Object> component(String key) {
        return db.sql("""
                select c.id, c.component_key as "key", c.name, c.description, c.component_type as "type",
                       c.component_format as "format", c.created_at as "created", c.updated_at as "lastUpdated",
                       c.deleted_at as "deletedAt"
                  from component c where c.component_key = ?""")
                .param(key).query().listOfRows().stream().findFirst()
                .map(row -> Rows.clean(List.of(row)).getFirst())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No component " + key));
    }

    private long componentId(String key) {
        return db.sql("select id from component where component_key = ?").param(key).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No component " + key));
    }

    private List<Map<String, Object>> withEditorLinks(List<Map<String, Object>> rows) {
        String author = properties.aem().authorUrl();
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Map<String, Object> copy = new LinkedHashMap<>(row);
            copy.put("aemUrl", author + "/editor.html" + row.get("path") + ".html");
            result.add(copy);
        }
        return result;
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() || value.equals("all") ? null : value;
    }
}
