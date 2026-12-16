-- Component Report: initial schema.
-- "Current" tables are replaced by each successful scan; component_snapshot keeps history.

create table source_repository (
    id              bigserial primary key,
    full_name       text not null unique,          -- e.g. "my-org/design-system"
    url             text not null,
    default_branch  text,
    last_synced_sha text,                          -- commit the last sync read
    last_synced_at  timestamptz
);

create table component (
    id              bigserial primary key,
    component_key   text not null unique,          -- the componentId shared by GitHub and AEM
    name            text not null,
    description     text,
    component_type  text,                          -- Atom, Molecule, Organism
    component_format text,                         -- Omni-Channel, React Legacy, HTL Legacy
    created_at      timestamptz,                   -- first commit of the component
    updated_at      timestamptz,                   -- last commit of the component
    deleted_at      timestamptz,                   -- set when it disappears from every repo
    first_seen_at   timestamptz not null default now()
);

create table component_repository (
    component_id    bigint not null references component(id) on delete cascade,
    repository_id   bigint not null references source_repository(id) on delete cascade,
    path_in_repo    text not null,
    primary key (component_id, repository_id)
);

create table page (
    id              bigserial primary key,
    environment     text not null default 'prod',
    aem_path        text not null,
    kind            text not null default 'page',  -- page, experience-fragment, template
    title           text,
    language        text,
    status          text,                          -- draft, published, unpublished
    last_modified   timestamptz,
    first_seen_at   timestamptz not null default now(),
    last_seen_at    timestamptz not null default now(),
    is_deleted      boolean not null default false,
    unique (environment, aem_path)
);
create index page_title_idx on page (lower(title));

create table product_team (
    id              bigserial primary key,
    name            text not null unique,
    description     text,
    created_by      text,
    updated_at      timestamptz not null default now()
);

-- A team owns individual pages (page_id) or every page under a path (path_prefix).
create table product_team_page (
    id              bigserial primary key,
    product_team_id bigint not null references product_team(id) on delete cascade,
    page_id         bigint references page(id) on delete cascade,
    path_prefix     text,
    added_by        text,
    added_at        timestamptz not null default now(),
    check ((page_id is null) <> (path_prefix is null))
);
create unique index product_team_page_page_uq on product_team_page (page_id) where page_id is not null;
create unique index product_team_page_prefix_uq on product_team_page (product_team_id, path_prefix) where path_prefix is not null;

create table scan_run (
    id              bigserial primary key,
    environment     text not null default 'prod',
    trigger         text not null,                 -- push, nightly, manual
    started_by      text,
    started_at      timestamptz not null default now(),
    finished_at     timestamptz,
    status          text not null,                 -- running, succeeded, failed, stopped
    stop_requested  boolean not null default false,
    pages_total     integer,
    pages_scanned   integer not null default 0,
    error           text
);
create index scan_run_started_idx on scan_run (started_at desc);

create table page_component_usage (
    page_id         bigint not null references page(id) on delete cascade,
    component_id    bigint not null references component(id) on delete cascade,
    instance_count  integer not null,
    scan_run_id     bigint not null references scan_run(id),
    primary key (page_id, component_id)
);
create index pcu_component_idx on page_component_usage (component_id);

-- ancestor_path: component keys above the child, outermost first, joined with '>'.
create table component_nesting (
    page_id             bigint not null references page(id) on delete cascade,
    parent_component_id bigint not null references component(id) on delete cascade,
    child_component_id  bigint not null references component(id) on delete cascade,
    ancestor_path       text not null,
    instance_count      integer not null,
    primary key (page_id, child_component_id, ancestor_path)
);
create index nesting_parent_idx on component_nesting (parent_component_id);
create index nesting_child_idx on component_nesting (child_component_id);

create table component_snapshot (
    scan_run_id         bigint not null references scan_run(id) on delete cascade,
    scanned_at          timestamptz not null,
    component_id        bigint not null references component(id) on delete cascade,
    page_count          integer not null,
    instance_count      integer not null,
    product_team_count  integer not null,
    primary key (scan_run_id, component_id)
);
create index snapshot_component_idx on component_snapshot (component_id, scanned_at);

create table unmatched_component_id (
    component_key   text primary key,
    instance_count  integer not null,
    page_count      integer not null,
    last_seen_at    timestamptz not null
);

-- Which product team each page belongs to: a page assigned directly wins,
-- otherwise the team with the longest matching path prefix.
create view page_team as
select p.id as page_id,
       coalesce(
         (select ptp.product_team_id from product_team_page ptp where ptp.page_id = p.id limit 1),
         (select ptp.product_team_id
            from product_team_page ptp
           where ptp.path_prefix is not null
             and (p.aem_path = ptp.path_prefix or p.aem_path like ptp.path_prefix || '/%')
           order by length(ptp.path_prefix) desc
           limit 1)
       ) as product_team_id
from page p;
