import { useState } from "react";
import { useLocation, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { CircleCheck, CircleDashed, Search, X } from "lucide-react";
import { api, qs } from "@/lib/api";
import type { ComponentRow, Filters, Paged, Suggestion, Summary } from "@/lib/types";
import { formatDate, formatNumber } from "@/lib/format";
import { cn } from "@/lib/utils";
import { useDebounced, useSearchState } from "@/hooks/useSearchState";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { Command, CommandGroup, CommandItem, CommandList } from "@/components/ui/command";
import { Input } from "@/components/ui/input";
import { Popover, PopoverAnchor, PopoverContent } from "@/components/ui/popover";
import { Table, TableBody, TableCell, TableHeader, TableRow } from "@/components/ui/table";
import { MultiSelectFilter } from "@/components/MultiSelectFilter";
import { ExportButton, Pagination, SortableHead } from "@/components/TableTools";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";

export function DashboardPage() {
  const { get, getAll, set } = useSearchState();
  const navigate = useNavigate();
  const location = useLocation();

  const filters = {
    q: get("q"),
    repo: getAll("repo"),
    type: getAll("type"),
    format: getAll("format"),
    usage: get("usage"),
    deleted: get("deleted") === "true",
    sort: get("sort", "count"),
    dir: get("dir", "desc"),
    page: Number(get("page", "0")),
  };
  const listUrl =
    "/api/components" +
    qs({
      q: filters.q, repo: filters.repo, type: filters.type, format: filters.format, usage: filters.usage,
      deleted: filters.deleted || undefined, sort: filters.sort, dir: filters.dir,
    });

  const list = useQuery({
    queryKey: ["components", listUrl, filters.page],
    queryFn: () => api.get<Paged<ComponentRow>>(listUrl + (listUrl.includes("?") ? "&" : "?") + `page=${filters.page}&size=25`),
    placeholderData: keepPreviousData,
  });
  const options = useQuery({ queryKey: ["filters"], queryFn: () => api.get<Filters>("/api/filters") });
  const summary = useQuery({ queryKey: ["summary"], queryFn: () => api.get<Summary>("/api/summary") });

  const openComponent = (key: string) =>
    navigate(`/components/${encodeURIComponent(key)}`, { state: { from: location.pathname + location.search } });

  const activeChips = [
    ...filters.repo.map((v) => ({ key: "repo", value: v, label: `Repository: ${v}` })),
    ...filters.type.map((v) => ({ key: "type", value: v, label: `Type: ${v}` })),
    ...filters.format.map((v) => ({ key: "format", value: v, label: `Format: ${v}` })),
    ...(filters.usage ? [{ key: "usage", value: filters.usage, label: filters.usage === "used" ? "Used only" : "Unused only" }] : []),
    ...(filters.q ? [{ key: "q", value: filters.q, label: `Name: “${filters.q}”` }] : []),
  ];
  const removeChip = (key: string, value: string) => {
    if (key === "usage" || key === "q") set({ [key]: null });
    else set({ [key]: getAll(key).filter((v) => v !== value) });
  };

  return (
    <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_300px]">
      <section className="min-w-0 space-y-4">
        <div>
          <h1 className="text-2xl font-semibold">Components</h1>
          <p className="text-sm text-muted-foreground">How often each design-system component is used on AEM pages, most used first.</p>
        </div>

        <Card className="gap-3">
          <CardContent className="space-y-3">
            <div className="flex flex-wrap items-center gap-2">
              <ComponentSearch key={filters.q} initial={filters.q} onApply={(q) => set({ q })} onPick={openComponent} />
              <MultiSelectFilter label="Repository" options={options.data?.repositories ?? []} selected={filters.repo} onChange={(v) => set({ repo: v })} />
              <MultiSelectFilter label="Type" options={options.data?.types ?? []} selected={filters.type} onChange={(v) => set({ type: v })} />
              <MultiSelectFilter label="Format" options={options.data?.formats ?? []} selected={filters.format} onChange={(v) => set({ format: v })} />
              <label className="ml-1 flex items-center gap-2 text-sm text-muted-foreground">
                <Checkbox checked={filters.deleted} onCheckedChange={(c) => set({ deleted: c === true ? "true" : null })} />
                Show deleted
              </label>
              <div className="ml-auto">
                <ExportButton url={listUrl} />
              </div>
            </div>

            {activeChips.length > 0 && (
              <div className="flex flex-wrap items-center gap-2">
                {activeChips.map((chip) => (
                  <Badge key={chip.key + chip.value} variant="secondary" className="gap-1 pr-1">
                    {chip.label}
                    <button type="button" aria-label={`Remove ${chip.label}`} className="rounded-sm p-0.5 hover:bg-background" onClick={() => removeChip(chip.key, chip.value)}>
                      <X className="size-3" />
                    </button>
                  </Badge>
                ))}
                <Button variant="link" size="sm" className="h-auto px-1" onClick={() => set({ q: null, repo: null, type: null, format: null, usage: null })}>
                  Clear all
                </Button>
              </div>
            )}

            {list.isLoading ? (
              <LoadingRows rows={8} />
            ) : list.isError ? (
              <ErrorState error={list.error} onRetry={() => list.refetch()} />
            ) : list.data && list.data.items.length === 0 ? (
              <EmptyState title="No components match">
                {activeChips.length > 0 ? "Try removing a filter." : "Run a scan from Scan history to load components."}
              </EmptyState>
            ) : (
              <>
                <Table className={cn(list.isFetching && "opacity-70 transition-opacity")}>
                  <TableHeader>
                    <TableRow className="hover:bg-transparent">
                      <SortableHead label="Component" column="name" sort={filters.sort} dir={filters.dir} onSort={(s, d) => set({ sort: s, dir: d })} />
                      <SortableHead label="Repositories" column="repositories" sort={filters.sort} dir={filters.dir} onSort={(s, d) => set({ sort: s, dir: d })} />
                      <SortableHead label="Type" column="type" sort={filters.sort} dir={filters.dir} onSort={(s, d) => set({ sort: s, dir: d })} />
                      <SortableHead label="Format" column="format" sort={filters.sort} dir={filters.dir} onSort={(s, d) => set({ sort: s, dir: d })} />
                      <SortableHead label="Last modified" column="lastModified" sort={filters.sort} dir={filters.dir} onSort={(s, d) => set({ sort: s, dir: d })} />
                      <SortableHead label="Count" column="count" sort={filters.sort} dir={filters.dir} onSort={(s, d) => set({ sort: s, dir: d })} className="text-right" />
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {list.data?.items.map((row) => (
                      <TableRow
                        key={row.key}
                        className="cursor-pointer"
                        tabIndex={0}
                        onClick={() => openComponent(row.key)}
                        onKeyDown={(e) => e.key === "Enter" && openComponent(row.key)}
                      >
                        <TableCell>
                          <div className="font-medium text-heading">{row.name}</div>
                          <div className="text-xs text-muted-foreground">{row.key}</div>
                        </TableCell>
                        <TableCell>
                          <div className="flex flex-wrap gap-1">
                            {row.repositories.split(", ").filter(Boolean).map((r) => (
                              <Badge key={r} variant="outline">{r}</Badge>
                            ))}
                          </div>
                        </TableCell>
                        <TableCell>{row.type ?? "—"}</TableCell>
                        <TableCell>{row.format ?? "—"}</TableCell>
                        <TableCell>{formatDate(row.lastModified)}</TableCell>
                        <TableCell className="text-right">
                          {row.deletedAt ? (
                            <Badge variant="destructive">Deleted</Badge>
                          ) : row.count === 0 ? (
                            <span className="inline-flex items-center gap-2">
                              <Badge variant="muted">Unused</Badge>
                              <span className="tabular-nums text-muted-foreground">0</span>
                            </span>
                          ) : (
                            <span className="font-semibold tabular-nums text-heading">{formatNumber(row.count)}</span>
                          )}
                        </TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
                {list.data && (
                  <Pagination page={list.data.page} size={list.data.size} total={list.data.total} onPage={(p) => set({ page: String(p) }, false)} />
                )}
              </>
            )}
          </CardContent>
        </Card>
      </section>

      <aside className="space-y-4">
        <AnalyticSummary summary={summary.data} loading={summary.isLoading} usage={filters.usage} onUsage={(usage) => set({ usage })} />
      </aside>
    </div>
  );
}

/** Search box: after 3 letters it suggests up to 10 components, most used first. */
function ComponentSearch({
  initial, onApply, onPick,
}: {
  initial: string;
  onApply: (q: string) => void;
  onPick: (key: string) => void;
}) {
  const [term, setTerm] = useState(initial);
  const [open, setOpen] = useState(false);
  const debounced = useDebounced(term.trim(), 250);
  const suggestions = useQuery({
    queryKey: ["suggest", debounced],
    queryFn: () => api.get<Suggestion[]>(`/api/components/suggest${qs({ q: debounced })}`),
    enabled: debounced.length >= 3,
  });
  const showList = open && term.trim().length >= 3;

  return (
    <Popover open={showList} onOpenChange={setOpen}>
      <PopoverAnchor asChild>
        <div className="relative w-full sm:w-72">
          <Search className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
          <Input
            value={term}
            placeholder="Search component name"
            aria-label="Search component name"
            className="pl-8"
            onFocus={() => setOpen(true)}
            onChange={(e) => {
              setTerm(e.target.value);
              setOpen(true);
              if (e.target.value === "") onApply("");
            }}
            onKeyDown={(e) => {
              if (e.key === "Enter") {
                onApply(term.trim());
                setOpen(false);
              }
              if (e.key === "Escape") setOpen(false);
            }}
          />
        </div>
      </PopoverAnchor>
      <PopoverContent
        className="w-[var(--radix-popover-trigger-width)] min-w-72 p-0"
        onOpenAutoFocus={(e) => e.preventDefault()}
        onInteractOutside={(e) => {
          if ((e.target as HTMLElement).closest("input")) e.preventDefault();
        }}
      >
        <Command shouldFilter={false}>
          <CommandList>
            {suggestions.isFetching && !suggestions.data && <p className="p-3 text-sm text-muted-foreground">Searching…</p>}
            {suggestions.data && suggestions.data.length === 0 && <p className="p-3 text-sm text-muted-foreground">No components match “{term}”</p>}
            {suggestions.data && suggestions.data.length > 0 && (
              <CommandGroup heading="Most used matches">
                {suggestions.data.map((s) => (
                  <CommandItem key={s.key} value={s.key} onSelect={() => onPick(s.key)}>
                    <span className="flex-1 truncate">
                      <span className="font-medium text-heading">{s.name}</span>
                      {s.type && <span className="ml-2 text-xs text-muted-foreground">{s.type}</span>}
                    </span>
                    <span className="tabular-nums text-muted-foreground">{formatNumber(s.count)}</span>
                  </CommandItem>
                ))}
              </CommandGroup>
            )}
          </CommandList>
        </Command>
        <p className="border-t px-3 py-2 text-xs text-muted-foreground">Press Enter to filter the table by “{term}”</p>
      </PopoverContent>
    </Popover>
  );
}

/** Sidebar: total components, with used and unused nested under it. Clicking filters the table. */
function AnalyticSummary({
  summary, loading, usage, onUsage,
}: {
  summary?: Summary;
  loading: boolean;
  usage: string;
  onUsage: (usage: string | null) => void;
}) {
  const row = (active: boolean) =>
    cn(
      "flex w-full items-center justify-between rounded-md px-3 py-2 text-left transition-colors hover:bg-muted focus-visible:ring-[3px] focus-visible:ring-ring/50 outline-none",
      active && "bg-accent text-accent-foreground hover:bg-accent",
    );
  return (
    <Card>
      <CardHeader>
        <div>
          <CardTitle>Analytic Summary</CardTitle>
          <CardDescription className="mt-1.5">Click a number to filter the table.</CardDescription>
        </div>
      </CardHeader>
      <CardContent className="space-y-1">
        <button type="button" className={row(!usage)} onClick={() => onUsage(null)} aria-pressed={!usage}>
          <span className="font-medium text-heading">Total components</span>
          <span className="text-2xl font-semibold tabular-nums text-heading">{loading ? "…" : formatNumber(summary?.total)}</span>
        </button>
        <div className="ml-4 space-y-1 border-l pl-2">
          <button type="button" className={row(usage === "used")} onClick={() => onUsage(usage === "used" ? null : "used")} aria-pressed={usage === "used"}>
            <span className="inline-flex items-center gap-2 text-sm">
              <CircleCheck className="size-4 text-success" /> Used
            </span>
            <span className="text-lg font-semibold tabular-nums">{loading ? "…" : formatNumber(summary?.used)}</span>
          </button>
          <button type="button" className={row(usage === "unused")} onClick={() => onUsage(usage === "unused" ? null : "unused")} aria-pressed={usage === "unused"}>
            <span className="inline-flex items-center gap-2 text-sm">
              <CircleDashed className="size-4 text-muted-foreground" /> Unused
            </span>
            <span className="text-lg font-semibold tabular-nums">{loading ? "…" : formatNumber(summary?.unused)}</span>
          </button>
        </div>
      </CardContent>
    </Card>
  );
}
