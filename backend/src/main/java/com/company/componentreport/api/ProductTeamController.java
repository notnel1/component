package com.company.componentreport.api;

import static com.company.componentreport.support.Csv.col;

import com.company.componentreport.config.CurrentUser;
import com.company.componentreport.support.Csv;
import com.company.componentreport.support.Rows;
import com.company.componentreport.support.Sorts;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Create, edit and delete product teams, and choose which AEM pages belong to each. */
@RestController
@RequestMapping("/api")
public class ProductTeamController {

    private final JdbcClient db;

    public ProductTeamController(JdbcClient db) {
        this.db = db;
    }

    public record TeamRequest(@NotBlank @Size(max = 120) String name, @Size(max = 1000) String description) {}

    /** Either one page (pageId) or every page under a path (pathPrefix). */
    public record AssignmentRequest(Long pageId, String pathPrefix) {}

    @GetMapping("/product-teams")
    public ResponseEntity<?> teams(@RequestParam(required = false) String output) {
        List<Map<String, Object>> rows = db.sql("""
                select t.id, t.name, t.description, t.updated_at as "updatedAt",
                       (select count(*) from page_team pt join page p on p.id = pt.page_id
                         where pt.product_team_id = t.id and not p.is_deleted) as "pageCount"
                  from product_team t order by lower(t.name)""").query().listOfRows();
        if ("csv".equals(output)) {
            return Csv.download("product-teams", List.of(col("Product team", "name"),
                    col("Description", "description"), col("Pages", "pageCount"), col("Last updated", "updatedAt")), rows);
        }
        return ResponseEntity.ok(Rows.clean(rows));
    }

    @PostMapping("/product-teams")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@Valid @RequestBody TeamRequest request) {
        long id = db.sql("""
                insert into product_team (name, description, created_by) values (?, ?, ?) returning id""")
                .params(request.name().trim(), blankToNull(request.description()), CurrentUser.label())
                .query(Long.class).single();
        return Map.of("id", id);
    }

    @PutMapping("/product-teams/{id}")
    public void update(@PathVariable long id, @Valid @RequestBody TeamRequest request) {
        int changed = db.sql("update product_team set name = ?, description = ?, updated_at = now() where id = ?")
                .params(request.name().trim(), blankToNull(request.description()), id).update();
        if (changed == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @DeleteMapping("/product-teams/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        db.sql("delete from product_team where id = ?").param(id).update();
    }

    @GetMapping("/product-teams/{id}/pages")
    public ResponseEntity<?> assignments(@PathVariable long id, @RequestParam(required = false) String output) {
        List<Map<String, Object>> rows = db.sql("""
                select a.id, a.page_id as "pageId", a.path_prefix as "pathPrefix",
                       coalesce(a.path_prefix, p.aem_path) as "path", p.title,
                       case when a.path_prefix is null then 1
                            else (select count(*) from page p2
                                   where not p2.is_deleted
                                     and (p2.aem_path = a.path_prefix or p2.aem_path like a.path_prefix || '/%'))
                       end as "pageCount",
                       a.added_by as "addedBy", a.added_at as "addedAt"
                  from product_team_page a
                  left join page p on p.id = a.page_id
                 where a.product_team_id = ?
                 order by coalesce(a.path_prefix, p.aem_path)""").param(id).query().listOfRows();
        if ("csv".equals(output)) {
            return Csv.download("product-team-pages", List.of(col("Path", "path"), col("Title", "title"),
                    col("Pages covered", "pageCount"), col("Added by", "addedBy"), col("Added", "addedAt")), rows);
        }
        return ResponseEntity.ok(Rows.clean(rows));
    }

    @PostMapping("/product-teams/{id}/pages")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public void assign(@PathVariable long id, @RequestBody AssignmentRequest request) {
        boolean hasPage = request.pageId() != null;
        boolean hasPrefix = request.pathPrefix() != null && !request.pathPrefix().isBlank();
        if (hasPage == hasPrefix) {
            throw new IllegalArgumentException("Send either pageId or pathPrefix");
        }
        if (hasPage) {
            // A page belongs to one team directly; assigning it again moves it.
            db.sql("delete from product_team_page where page_id = ?").param(request.pageId()).update();
            db.sql("insert into product_team_page (product_team_id, page_id, added_by) values (?, ?, ?)")
                    .params(id, request.pageId(), CurrentUser.label()).update();
        } else {
            String prefix = request.pathPrefix().trim().replaceAll("/+$", "");
            if (!prefix.startsWith("/")) {
                throw new IllegalArgumentException("A path must start with /, for example /content/site/en/login");
            }
            db.sql("""
                    insert into product_team_page (product_team_id, path_prefix, added_by) values (?, ?, ?)
                    on conflict do nothing""").params(id, prefix, CurrentUser.label()).update();
        }
        db.sql("update product_team set updated_at = now() where id = ?").param(id).update();
    }

    @DeleteMapping("/product-teams/{id}/pages/{assignmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unassign(@PathVariable long id, @PathVariable long assignmentId) {
        db.sql("delete from product_team_page where id = ? and product_team_id = ?").params(assignmentId, id).update();
        db.sql("update product_team set updated_at = now() where id = ?").param(id).update();
    }

    private static final Map<String, String> PAGE_SORTS = Map.of(
            "path", "p.aem_path", "title", "lower(p.title)", "kind", "p.kind",
            "productTeam", "lower(t.name)", "lastModified", "p.last_modified");

    /** Scanned pages, for picking pages to assign and for the "Unassigned pages" tab. */
    @GetMapping("/pages")
    public ResponseEntity<?> pages(@RequestParam(required = false) String q,
                                   @RequestParam(defaultValue = "false") boolean unassigned,
                                   @RequestParam(defaultValue = "path") String sort,
                                   @RequestParam(defaultValue = "asc") String dir,
                                   @RequestParam(required = false) Integer page,
                                   @RequestParam(required = false) Integer size,
                                   @RequestParam(required = false) String output) {
        Map<String, Object> params = new HashMap<>();
        StringBuilder sql = new StringBuilder("""
                select p.id, p.aem_path as "path", p.title, p.kind, p.environment, p.language,
                       p.last_modified as "lastModified", t.name as "productTeam",
                       count(*) over () as "_total"
                  from page p
                  left join page_team pt on pt.page_id = p.id
                  left join product_team t on t.id = pt.product_team_id
                 where not p.is_deleted""");
        if (q != null && !q.isBlank()) {
            sql.append(" and (p.title ilike :q or p.aem_path ilike :q)");
            params.put("q", "%" + q.trim() + "%");
        }
        if (unassigned) {
            sql.append(" and pt.product_team_id is null");
        }
        sql.append(Sorts.orderBy(sort, dir, PAGE_SORTS, "path"));
        if ("csv".equals(output)) {
            return Csv.download(unassigned ? "unassigned-pages" : "pages", List.of(col("Path", "path"),
                    col("Title", "title"), col("Kind", "kind"), col("Product team", "productTeam"),
                    col("Environment", "environment"), col("Language", "language"),
                    col("Last modified", "lastModified")), db.sql(sql.toString()).params(params).query().listOfRows());
        }
        int p = Sorts.page(page);
        int s = Sorts.size(size);
        params.put("limit", s);
        params.put("offset", p * s);
        sql.append(" limit :limit offset :offset");
        return ResponseEntity.ok(Rows.paged(db.sql(sql.toString()).params(params).query().listOfRows(), p, s));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
