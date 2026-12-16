import { Fragment } from "react";
import { Link, useLocation, useParams } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Bar, BarChart, CartesianGrid, LabelList, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { ExternalLink, GitBranch } from "lucide-react";
import { api, ApiError, qs } from "@/lib/api";
import type {
  ChildUsage, ComponentDetail, ComponentStats, Filters, PageUsage, Paged, ParentUsage, ProductUsage, Trend,
} from "@/lib/types";
import { formatDate, formatNumber } from "@/lib/format";
import { useSearchState } from "@/hooks/useSearchState";
import { Badge } from "@/components/ui/badge";
import {
  Breadcrumb, BreadcrumbEllipsis, BreadcrumbItem, BreadcrumbLink, BreadcrumbList, BreadcrumbPage, BreadcrumbSeparator,
} from "@/components/ui/breadcrumb";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuLabel, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Skeleton } from "@/components/ui/skeleton";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { ToggleGroup, ToggleGroupItem } from "@/components/ui/toggle-group";
import { ExportButton, Pagination, SortableHead } from "@/components/TableTools";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";
import { NotFoundPage } from "@/pages/NotFoundPage";

const RANGES = [
  { value: "1m", label: "1M" },
  { value: "3m", label: "3M" },
  { value: "6m", label: "6M" },
  { value: "1y", label: "1Y" },
  { value: "2y", label: "2Y" },
  { value: "all", label: "All" },
];

export function ComponentDetailPage() {
  const { key = "" } = useParams();
  const base = `/api/components/${encodeURIComponent(key)}`;
  const detail = useQuery({ queryKey: ["component", key], queryFn: () => api.get<ComponentDetail>(base) });

  if (detail.error instanceof ApiError && detail.error.status === 404) return <NotFoundPage />;
  if (detail.isError) return <ErrorState error={detail.error} onRetry={() => detail.refetch()} />;

  return (
    <div className="space-y-5">
      <ParentBreadcrumb detail={detail.data} />

      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_320px]">
        <div className="min-w-0 space-y-6">
          <OverviewSection detail={detail.data} />
          <UsageOverTime base={base} componentKey={key} />
          <AdoptionByProduct base={base} />
          <Placement base={base} />
        </div>
        <aside className="space-y-4">
          <AnalyticsSummary base={base} />
          <NestedElements base={base} />
        </aside>
      </div>
    </div>
  );
}

/** Dashboard > Component A > Component B > this component. Each crumb opens that component. */
function ParentBreadcrumb({ detail }: { detail?: ComponentDetail }) {
  const location = useLocation();
  const from = (location.state as { from?: string } | null)?.from ?? "/";
  const [main, ...others] = detail?.parentChains ?? [];

  return (
    <Breadcrumb>
      <BreadcrumbList>
        <BreadcrumbItem>
          <BreadcrumbLink asChild>
            <Link to={from}>Dashboard</Link>
          </BreadcrumbLink>
        </BreadcrumbItem>
        {others.length > 0 && (
          <>
            <BreadcrumbSeparator />
            <BreadcrumbItem>
              <DropdownMenu>
                <DropdownMenuTrigger className="rounded-sm hover:text-primary-strong" aria-label="Other places this component is used">
                  <BreadcrumbEllipsis />
                </DropdownMenuTrigger>
                <DropdownMenuContent align="start" className="max-w-md">
                  <DropdownMenuLabel>Also placed inside</DropdownMenuLabel>
                  {others.map((chain) => (
                    <DropdownMenuItem key={chain.components.map((c) => c.key).join(">")} asChild>
                      <Link to={`/components/${encodeURIComponent(chain.components[chain.components.length - 1].key)}`}>
                        <span className="flex-1 truncate">{chain.components.map((c) => c.name).join(" › ")}</span>
                        <span className="text-xs tabular-nums text-muted-foreground">{chain.instances}×</span>
                      </Link>
                    </DropdownMenuItem>
                  ))}
                </DropdownMenuContent>
              </DropdownMenu>
            </BreadcrumbItem>
          </>
        )}
        {main?.components.map((c) => (
          <Fragment key={c.key}>
            <BreadcrumbSeparator />
            <BreadcrumbItem>
              <BreadcrumbLink asChild>
                <Link to={`/components/${encodeURIComponent(c.key)}`}>{c.name}</Link>
              </BreadcrumbLink>
            </BreadcrumbItem>
          </Fragment>
        ))}
        <BreadcrumbSeparator />
        <BreadcrumbItem>
          <BreadcrumbPage>{detail?.name ?? "…"}</BreadcrumbPage>
        </BreadcrumbItem>
      </BreadcrumbList>
    </Breadcrumb>
  );
}

/** Section 1. */
function OverviewSection({ detail }: { detail?: ComponentDetail }) {
  if (!detail) {
    return (
      <Card>
        <CardContent className="space-y-3">
          <Skeleton className="h-8 w-1/3" />
          <Skeleton className="h-4 w-2/3" />
          <Skeleton className="h-20 w-full" />
        </CardContent>
      </Card>
    );
  }
  const fields: [string, React.ReactNode][] = [
    ["Type", detail.type ?? "—"],
    ["Format", detail.format ?? "—"],
    ["Last updated", formatDate(detail.lastUpdated)],
    ["Created", formatDate(detail.created)],
  ];
  return (
    <Card>
      <CardContent className="space-y-5">
        <div className="space-y-2">
          <div className="flex flex-wrap items-center gap-3">
            <h1 className="text-2xl font-semibold">{detail.name}</h1>
            {detail.deletedAt && <Badge variant="destructive">Deleted {formatDate(detail.deletedAt)}</Badge>}
          </div>
          <p className="text-sm text-muted-foreground">
            <code className="rounded bg-muted px-1.5 py-0.5 text-xs">{detail.key}</code>
          </p>
          <p className="max-w-3xl text-sm">{detail.description ?? <span className="text-muted-foreground">No description.</span>}</p>
          {detail.deletedAt && (
            <p className="text-sm text-muted-foreground">
              This component was removed from GitHub. Its history stays here, but it no longer counts toward totals.
            </p>
          )}
        </div>
        <dl className="grid gap-x-8 gap-y-4 sm:grid-cols-2 xl:grid-cols-3">
          <div className="space-y-1 sm:col-span-2 xl:col-span-3">
            <dt className="text-xs font-medium uppercase tracking-wide text-muted-foreground">Repositories</dt>
            <dd className="flex flex-wrap gap-2">
              {detail.repositories.length === 0 && "—"}
              {detail.repositories.map((r) => (
                <a key={r.name} href={r.url} target="_blank" rel="noreferrer" className="inline-flex items-center gap-1.5 rounded-md border px-2 py-1 text-sm hover:border-primary hover:text-primary-strong">
                  <GitBranch className="size-3.5" /> {r.name}
                  <span className="text-muted-foreground">/{r.path}</span>
                  <ExternalLink className="size-3" />
                </a>
              ))}
            </dd>
          </div>
          {fields.map(([label, value]) => (
            <div key={label} className="space-y-1">
              <dt className="text-xs font-medium uppercase tracking-wide text-muted-foreground">{label}</dt>
              <dd className="text-sm font-medium text-heading">{value}</dd>
            </div>
          ))}
        </dl>
      </CardContent>
    </Card>
  );
}

/** Section 2. */
function UsageOverTime({ base, componentKey }: { base: string; componentKey: string }) {
  const { get, set } = useSearchState();
  const range = get("range", "6m");
  const url = `${base}/trend${qs({ range })}`;
  const trend = useQuery({ queryKey: ["trend", componentKey, range], queryFn: () => api.get<Trend>(url), placeholderData: keepPreviousData });

  const points = (trend.data?.points ?? []).map((p) => ({
    ...p,
    label: new Date(p.period).toLocaleDateString(undefined, trend.data?.unit === "week" ? { month: "short", day: "numeric" } : { month: "short", year: "numeric" }),
  }));

  return (
    <Card>
      <CardHeader className="flex-wrap">
        <div>
          <CardTitle>Usage over time</CardTitle>
          <CardDescription className="mt-1.5">
            Instances at the last scan of each {trend.data?.unit ?? "month"}.
            {trend.data?.firstScan && ` History starts ${formatDate(trend.data.firstScan)}.`}
          </CardDescription>
        </div>
        <div className="flex items-center gap-2">
          <ToggleGroup type="single" value={range} onValueChange={(v) => v && set({ range: v }, false)} aria-label="Time range">
            {RANGES.map((r) => (
              <ToggleGroupItem key={r.value} value={r.value}>{r.label}</ToggleGroupItem>
            ))}
          </ToggleGroup>
          <ExportButton url={url} label="CSV" />
        </div>
      </CardHeader>
      <CardContent>
        {trend.isLoading ? (
          <Skeleton className="h-64 w-full" />
        ) : trend.isError ? (
          <ErrorState error={trend.error} onRetry={() => trend.refetch()} />
        ) : points.length === 0 ? (
          <EmptyState title="No history in this range yet">Each scan adds a point. Try a longer range.</EmptyState>
        ) : (
          <div className="h-64" role="img" aria-label={`Usage over time for ${componentKey}`}>
            <ResponsiveContainer width="100%" height="100%">
              <LineChart data={points} margin={{ top: 8, right: 16, bottom: 0, left: -8 }}>
                <CartesianGrid vertical={false} stroke="var(--chart-grid)" />
                <XAxis dataKey="label" tickLine={false} axisLine={false} tick={{ fontSize: 12, fill: "var(--muted-foreground)" }} />
                <YAxis allowDecimals={false} tickLine={false} axisLine={false} tick={{ fontSize: 12, fill: "var(--muted-foreground)" }} />
                <Tooltip content={<TrendTooltip />} />
                <Line type="monotone" dataKey="instances" name="Instances" stroke="var(--chart-1)" strokeWidth={2.5} dot={{ r: 3, fill: "var(--chart-1)" }} activeDot={{ r: 5 }} />
              </LineChart>
            </ResponsiveContainer>
          </div>
        )}
      </CardContent>
    </Card>
  );
}

function TrendTooltip({ active, payload }: { active?: boolean; payload?: { payload: { label: string; instances: number; pages: number } }[] }) {
  if (!active || !payload?.length) return null;
  const p = payload[0].payload;
  return (
    <div className="rounded-md border bg-background px-3 py-2 text-sm shadow-md">
      <div className="font-medium text-heading">{p.label}</div>
      <div>{formatNumber(p.instances)} instances</div>
      <div className="text-muted-foreground">on {formatNumber(p.pages)} pages</div>
    </div>
  );
}

/** Section 3: horizontal bars, one per product team. */
function AdoptionByProduct({ base }: { base: string }) {
  const url = `${base}/products`;
  const products = useQuery({ queryKey: ["products", url], queryFn: () => api.get<ProductUsage[]>(url) });

  const rows = products.data ?? [];
  const top = rows.slice(0, 10);
  const rest = rows.slice(10);
  const data = rest.length
    ? [...top, { product: `Other (${rest.length})`, instances: rest.reduce((s, r) => s + r.instances, 0), pages: rest.reduce((s, r) => s + r.pages, 0) }]
    : top;

  return (
    <Card>
      <CardHeader>
        <div>
          <CardTitle>Component adoption by product</CardTitle>
          <CardDescription className="mt-1.5">Instances per product team. Assign pages to teams on the Product teams page.</CardDescription>
        </div>
        <ExportButton url={url} label="CSV" />
      </CardHeader>
      <CardContent>
        {products.isLoading ? (
          <Skeleton className="h-48 w-full" />
        ) : products.isError ? (
          <ErrorState error={products.error} onRetry={() => products.refetch()} />
        ) : data.length === 0 ? (
          <EmptyState title="Not used on any page yet" />
        ) : (
          <div style={{ height: Math.max(120, data.length * 40 + 20) }} role="img" aria-label="Component adoption by product">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart data={data} layout="vertical" margin={{ top: 0, right: 48, bottom: 0, left: 0 }}>
                <XAxis type="number" hide allowDecimals={false} />
                <YAxis type="category" dataKey="product" width={160} tickLine={false} axisLine={false} tick={{ fontSize: 13, fill: "var(--heading)" }} />
                <Tooltip cursor={{ fill: "var(--muted)" }} content={<ProductTooltip />} />
                <Bar dataKey="instances" fill="var(--chart-1)" radius={[0, 4, 4, 0]} barSize={22}>
                  <LabelList dataKey="instances" position="right" style={{ fontSize: 12, fill: "var(--heading)", fontWeight: 600 }} />
                </Bar>
              </BarChart>
            </ResponsiveContainer>
          </div>
        )}
      </CardContent>
    </Card>
  );
}

function ProductTooltip({ active, payload }: { active?: boolean; payload?: { payload: ProductUsage }[] }) {
  if (!active || !payload?.length) return null;
  const p = payload[0].payload;
  return (
    <div className="rounded-md border bg-background px-3 py-2 text-sm shadow-md">
      <div className="font-medium text-heading">{p.product}</div>
      <div>{formatNumber(p.instances)} instances on {formatNumber(p.pages)} pages</div>
    </div>
  );
}

/** Section 4: where it is used. Pages, or the components it sits inside. */
function Placement({ base }: { base: string }) {
  const { get, set } = useSearchState();
  const view = get("placement", "pages");
  const env = get("env", "all");
  const filters = useQuery({ queryKey: ["filters"], queryFn: () => api.get<Filters>("/api/filters") });
  const environments = filters.data?.environments ?? [];

  return (
    <Card>
      <Tabs value={view} onValueChange={(v) => set({ placement: v }, false)} className="gap-4">
        <CardHeader className="flex-wrap">
          <div>
            <CardTitle>Placement</CardTitle>
            <CardDescription className="mt-1.5">Where this component is used.</CardDescription>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <ToggleGroup type="single" value={env} onValueChange={(v) => v && set({ env: v })} aria-label="Environment">
              <ToggleGroupItem value="all">All</ToggleGroupItem>
              {["prod", "dev"].map((e) => (
                <ToggleGroupItem key={e} value={e} disabled={!environments.includes(e)} title={environments.includes(e) ? undefined : `No ${e} pages scanned yet`}>
                  {e === "prod" ? "Prod" : "Dev"}
                </ToggleGroupItem>
              ))}
            </ToggleGroup>
            <TabsList>
              <TabsTrigger value="pages">Pages</TabsTrigger>
              <TabsTrigger value="parents">Component placement</TabsTrigger>
            </TabsList>
          </div>
        </CardHeader>
        <CardContent>
          <TabsContent value="pages">
            <PagesTable base={base} env={env} />
          </TabsContent>
          <TabsContent value="parents">
            <ParentsTable base={base} env={env} />
          </TabsContent>
        </CardContent>
      </Tabs>
    </Card>
  );
}

function PagesTable({ base, env }: { base: string; env: string }) {
  const { get, set } = useSearchState();
  const sort = get("psort", "count");
  const dir = get("pdir", "desc");
  const page = Number(get("ppage", "0"));
  const url = `${base}/pages${qs({ env: env === "all" ? undefined : env, sort, dir })}`;
  const pages = useQuery({
    queryKey: ["pages", url, page],
    queryFn: () => api.get<Paged<PageUsage>>(`${url}${url.includes("?") ? "&" : "?"}page=${page}&size=20`),
    placeholderData: keepPreviousData,
  });
  const onSort = (s: string, d: string) => set({ psort: s, pdir: d, ppage: null }, false);

  if (pages.isLoading) return <LoadingRows />;
  if (pages.isError) return <ErrorState error={pages.error} onRetry={() => pages.refetch()} />;
  if (!pages.data || pages.data.items.length === 0) return <EmptyState title="Not used on any page" />;
  return (
    <div className="space-y-2">
      <div className="flex justify-end">
        <ExportButton url={url} />
      </div>
      <Table>
        <TableHeader>
          <TableRow className="hover:bg-transparent">
            <SortableHead label="Page name" column="name" sort={sort} dir={dir} onSort={onSort} />
            <SortableHead label="Product team" column="productTeam" sort={sort} dir={dir} onSort={onSort} />
            <SortableHead label="Environment" column="environment" sort={sort} dir={dir} onSort={onSort} />
            <SortableHead label="Language" column="language" sort={sort} dir={dir} onSort={onSort} />
            <SortableHead label="Last modified" column="lastModified" sort={sort} dir={dir} onSort={onSort} />
            <SortableHead label="Count" column="count" sort={sort} dir={dir} onSort={onSort} className="text-right" />
          </TableRow>
        </TableHeader>
        <TableBody>
          {pages.data.items.map((p) => (
            <TableRow key={p.path}>
              <TableCell>
                <a href={p.aemUrl} target="_blank" rel="noreferrer" className="inline-flex items-center gap-1 font-medium text-heading hover:text-primary-strong">
                  {p.name} <ExternalLink className="size-3" />
                </a>
                <div className="flex max-w-[26rem] flex-wrap items-center gap-x-2 gap-y-1 text-xs text-muted-foreground">
                  <span className="max-w-full truncate" title={p.path}>{p.path}</span>
                  {p.kind !== "page" && <Badge variant="muted">{p.kind === "experience-fragment" ? "Fragment" : "Template"}</Badge>}
                  {p.status !== "published" && <Badge variant="warning">{p.status === "draft" ? "Draft" : "Unpublished"}</Badge>}
                </div>
              </TableCell>
              <TableCell className={p.productTeam === "Unassigned" ? "text-muted-foreground" : undefined}>{p.productTeam}</TableCell>
              <TableCell className="capitalize">{p.environment}</TableCell>
              <TableCell>{p.language ?? "—"}</TableCell>
              <TableCell>{formatDate(p.lastModified)}</TableCell>
              <TableCell className="text-right font-semibold tabular-nums text-heading">{p.count}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
      <Pagination page={pages.data.page} size={pages.data.size} total={pages.data.total} onPage={(p) => set({ ppage: String(p) }, false)} />
    </div>
  );
}

function ParentsTable({ base, env }: { base: string; env: string }) {
  const url = `${base}/parents${qs({ env: env === "all" ? undefined : env })}`;
  const parents = useQuery({ queryKey: ["parents", url], queryFn: () => api.get<ParentUsage[]>(url) });

  if (parents.isLoading) return <LoadingRows />;
  if (parents.isError) return <ErrorState error={parents.error} onRetry={() => parents.refetch()} />;
  if (!parents.data || parents.data.length === 0) {
    return <EmptyState title="Not placed inside other components">It is only used directly on pages.</EmptyState>;
  }
  return (
    <div className="space-y-2">
      <div className="flex justify-end">
        <ExportButton url={url} />
      </div>
      <Table>
        <TableHeader>
          <TableRow className="hover:bg-transparent">
            <TableHead>Parent component</TableHead>
            <TableHead>Repository</TableHead>
            <TableHead>Type</TableHead>
            <TableHead>Environment</TableHead>
            <TableHead>Last modified</TableHead>
            <TableHead className="text-right">Instances</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          {parents.data.map((p) => (
            <TableRow key={p.key + p.environment}>
              <TableCell>
                <Link to={`/components/${encodeURIComponent(p.key)}`} className="font-medium text-heading hover:text-primary-strong">
                  {p.name}
                </Link>
              </TableCell>
              <TableCell>{p.repositories || "—"}</TableCell>
              <TableCell>{p.type ?? "—"}</TableCell>
              <TableCell className="capitalize">{p.environment}</TableCell>
              <TableCell>{formatDate(p.lastModified)}</TableCell>
              <TableCell className="text-right font-semibold tabular-nums text-heading">{p.instances}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </Table>
    </div>
  );
}

/** Sidebar: Analytics summary. */
function AnalyticsSummary({ base }: { base: string }) {
  const stats = useQuery({ queryKey: ["stats", base], queryFn: () => api.get<ComponentStats>(`${base}/stats`) });
  const items: [string, number | undefined][] = [
    ["Total instances", stats.data?.instances],
    ["Products", stats.data?.products],
    ["Pages", stats.data?.pages],
    ["Parent components", stats.data?.parents],
  ];
  return (
    <Card>
      <CardHeader>
        <CardTitle>Analytics summary</CardTitle>
      </CardHeader>
      <CardContent>
        <dl className="grid grid-cols-2 gap-3">
          {items.map(([label, value]) => (
            <div key={label} className="flex flex-col justify-between rounded-lg bg-muted/60 p-3">
              <dt className="text-xs leading-tight text-muted-foreground">{label}</dt>
              <dd className="mt-1 text-2xl font-semibold tabular-nums text-heading">{stats.isLoading ? "…" : formatNumber(value)}</dd>
            </div>
          ))}
        </dl>
      </CardContent>
    </Card>
  );
}

/** Sidebar: components that use this one as their parent. */
function NestedElements({ base }: { base: string }) {
  const url = `${base}/children`;
  const children = useQuery({ queryKey: ["children", url], queryFn: () => api.get<ChildUsage[]>(url) });
  return (
    <Card>
      <CardHeader>
        <div>
          <CardTitle>Nested atomic elements</CardTitle>
          <CardDescription className="mt-1.5">Components placed inside this one.</CardDescription>
        </div>
        {children.data && children.data.length > 0 && <ExportButton url={url} label="CSV" />}
      </CardHeader>
      <CardContent>
        {children.isLoading ? (
          <LoadingRows rows={3} />
        ) : !children.data || children.data.length === 0 ? (
          <p className="text-sm text-muted-foreground">No components are nested inside this one.</p>
        ) : (
          <ul className="divide-y">
            {children.data.map((c) => (
              <li key={c.key}>
                <Link to={`/components/${encodeURIComponent(c.key)}`} className="flex items-center justify-between gap-2 py-2 text-sm hover:text-primary-strong">
                  <span>
                    <span className="font-medium text-heading">{c.name}</span>
                    {c.type && <span className="ml-2 text-xs text-muted-foreground">{c.type}</span>}
                  </span>
                  <span className="tabular-nums text-muted-foreground">{formatNumber(c.instances)}</span>
                </Link>
              </li>
            ))}
          </ul>
        )}
      </CardContent>
    </Card>
  );
}
