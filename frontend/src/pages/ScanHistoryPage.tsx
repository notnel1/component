import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { CircleCheck, CircleX, Loader2, Play, Square, OctagonX } from "lucide-react";
import { api } from "@/lib/api";
import type { CurrentScan, Paged, ScanRun, UnmatchedId } from "@/lib/types";
import { formatDateTime, formatDuration, formatNumber, timeAgo } from "@/lib/format";
import { useSearchState } from "@/hooks/useSearchState";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@/components/ui/card";
import { Progress } from "@/components/ui/progress";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { ExportButton, Pagination } from "@/components/TableTools";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";

const TRIGGER_LABEL: Record<ScanRun["trigger"], string> = { push: "GitHub push", nightly: "Nightly", manual: "Manual" };

export function StatusBadge({ status }: { status: ScanRun["status"] }) {
  switch (status) {
    case "succeeded":
      return <Badge variant="success"><CircleCheck /> Succeeded</Badge>;
    case "failed":
      return <Badge variant="destructive"><CircleX /> Failed</Badge>;
    case "stopped":
      return <Badge variant="muted"><OctagonX /> Stopped</Badge>;
    default:
      return <Badge><Loader2 className="animate-spin" /> Running</Badge>;
  }
}

export function ScanHistoryPage() {
  const client = useQueryClient();
  const { get, set } = useSearchState();
  const page = Number(get("page", "0"));

  const current = useQuery({
    queryKey: ["scans", "current"],
    queryFn: () => api.get<CurrentScan>("/api/scans/current"),
    refetchInterval: (q) => (q.state.data?.running ? 5000 : 30000),
  });
  const running = current.data?.running ?? null;
  const history = useQuery({
    queryKey: ["scans", "history", page],
    queryFn: () => api.get<Paged<ScanRun>>(`/api/scans?page=${page}&size=20`),
    refetchInterval: running ? 5000 : false,
    placeholderData: keepPreviousData,
  });
  const unmatched = useQuery({ queryKey: ["unmatched"], queryFn: () => api.get<UnmatchedId[]>("/api/unmatched") });

  const refresh = () => {
    client.invalidateQueries({ queryKey: ["scans"] });
  };
  const run = useMutation({ mutationFn: () => api.post<{ id: number }>("/api/scans"), onSuccess: refresh, onError: refresh });
  const stop = useMutation({ mutationFn: (id: number) => api.post(`/api/scans/${id}/stop`), onSuccess: refresh });

  const percent = running?.pagesTotal ? Math.round((running.pagesScanned / running.pagesTotal) * 100) : 0;
  const busy = !!running || run.isPending;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-2xl font-semibold">Scan history</h1>
          <p className="text-sm text-muted-foreground">
            Scans run on every GitHub push and every night. Each one reads all AEM pages and refreshes the counts.
          </p>
        </div>
        <Tooltip>
          <TooltipTrigger asChild>
            {/* span keeps the tooltip working while the button is disabled */}
            <span tabIndex={busy ? 0 : -1}>
              <Button onClick={() => run.mutate()} disabled={busy}>
                {busy ? <Loader2 className="animate-spin" /> : <Play />} Run scan
              </Button>
            </span>
          </TooltipTrigger>
          {busy && <TooltipContent>A scan is already running</TooltipContent>}
        </Tooltip>
      </div>

      <Card>
        <CardContent>
          {current.isLoading ? (
            <LoadingRows rows={2} />
          ) : running ? (
            <div className="space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <StatusBadge status="running" />
                  <span className="text-sm">
                    {TRIGGER_LABEL[running.trigger]} scan started {timeAgo(running.startedAt)} by {running.startedBy ?? "the system"}
                  </span>
                </div>
                <Button variant="outline" size="sm" onClick={() => stop.mutate(running.id)} disabled={running.stopRequested || stop.isPending}>
                  <Square /> {running.stopRequested ? "Stopping…" : "Stop scan"}
                </Button>
              </div>
              <Progress value={percent} aria-label="Scan progress" />
              <p className="text-sm text-muted-foreground">
                {running.pagesTotal
                  ? `${formatNumber(running.pagesScanned)} of ${formatNumber(running.pagesTotal)} pages (${percent}%)`
                  : "Reading the component catalog from GitHub…"}
              </p>
            </div>
          ) : current.data?.lastScan ? (
            <div className="flex flex-wrap items-center gap-3 text-sm">
              <StatusBadge status={current.data.lastScan.status} />
              <span>
                Last scan {timeAgo(current.data.lastScan.finishedAt ?? current.data.lastScan.startedAt)},{" "}
                {formatNumber(current.data.lastScan.pagesScanned)} pages in {formatDuration(current.data.lastScan.durationSeconds)}.
              </span>
              {current.data.lastScan.status !== "succeeded" && current.data.lastSuccessAt && (
                <span className="text-muted-foreground">The dashboard shows data from {formatDateTime(current.data.lastSuccessAt)}.</span>
              )}
            </div>
          ) : (
            <p className="text-sm text-muted-foreground">No scans yet. Click “Run scan” to load data for the first time.</p>
          )}
          {run.isError && <p className="mt-2 text-sm text-destructive">{(run.error as Error).message}</p>}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>All scans</CardTitle>
          <ExportButton url="/api/scans" />
        </CardHeader>
        <CardContent>
          {history.isLoading ? (
            <LoadingRows />
          ) : history.isError ? (
            <ErrorState error={history.error} onRetry={() => history.refetch()} />
          ) : !history.data?.items.length ? (
            <EmptyState title="No scans yet" />
          ) : (
            <>
              <Table>
                <TableHeader>
                  <TableRow className="hover:bg-transparent">
                    <TableHead>Started</TableHead>
                    <TableHead>Trigger</TableHead>
                    <TableHead>Started by</TableHead>
                    <TableHead>Duration</TableHead>
                    <TableHead className="text-right">Pages</TableHead>
                    <TableHead>Status</TableHead>
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {history.data.items.map((s) => (
                    <TableRow key={s.id} className="align-top">
                      <TableCell className="whitespace-nowrap">{formatDateTime(s.startedAt)}</TableCell>
                      <TableCell>{TRIGGER_LABEL[s.trigger] ?? s.trigger}</TableCell>
                      <TableCell className="text-muted-foreground">{s.startedBy ?? "—"}</TableCell>
                      <TableCell>{formatDuration(s.durationSeconds)}</TableCell>
                      <TableCell className="text-right tabular-nums">
                        {formatNumber(s.pagesScanned)}
                        {s.pagesTotal ? ` / ${formatNumber(s.pagesTotal)}` : ""}
                      </TableCell>
                      <TableCell>
                        <StatusBadge status={s.status} />
                        {s.error && <p className="mt-1 max-w-md text-xs text-destructive">{s.error}</p>}
                      </TableCell>
                    </TableRow>
                  ))}
                </TableBody>
              </Table>
              <Pagination page={history.data.page} size={history.data.size} total={history.data.total} onPage={(p) => set({ page: String(p) }, false)} />
            </>
          )}
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <div>
            <CardTitle>Component ids not found in GitHub</CardTitle>
            <CardDescription className="mt-1.5">
              These <code>componentId</code> values are on AEM pages but match no component in the configured repositories. Their usage is not counted.
            </CardDescription>
          </div>
          {!!unmatched.data?.length && <ExportButton url="/api/unmatched" />}
        </CardHeader>
        <CardContent>
          {!unmatched.data?.length ? (
            <p className="text-sm text-muted-foreground">None. Every id found in AEM matches a GitHub component.</p>
          ) : (
            <Table>
              <TableHeader>
                <TableRow className="hover:bg-transparent">
                  <TableHead>Component id</TableHead>
                  <TableHead className="text-right">Pages</TableHead>
                  <TableHead className="text-right">Instances</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {unmatched.data.map((u) => (
                  <TableRow key={u.componentId}>
                    <TableCell><code className="text-sm">{u.componentId}</code></TableCell>
                    <TableCell className="text-right tabular-nums">{formatNumber(u.pages)}</TableCell>
                    <TableCell className="text-right tabular-nums">{formatNumber(u.instances)}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}
        </CardContent>
      </Card>
    </div>
  );
}
