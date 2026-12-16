import { useState } from "react";
import { keepPreviousData, useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { FolderTree, Pencil, Plus, Search, Trash2, X } from "lucide-react";
import { api, qs } from "@/lib/api";
import type { Paged, PageRow, ProductTeam, TeamAssignment } from "@/lib/types";
import { formatDate, formatNumber } from "@/lib/format";
import { useDebounced, useSearchState } from "@/hooks/useSearchState";
import {
  AlertDialog, AlertDialogAction, AlertDialogCancel, AlertDialogContent, AlertDialogDescription, AlertDialogFooter,
  AlertDialogHeader, AlertDialogTitle, AlertDialogTrigger,
} from "@/components/ui/alert-dialog";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import {
  Dialog, DialogDescription, DialogContent, DialogFooter, DialogHeader, DialogTitle, SheetContent,
} from "@/components/ui/dialog";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { Tabs, TabsContent, TabsList, TabsTrigger } from "@/components/ui/tabs";
import { Textarea } from "@/components/ui/textarea";
import { ExportButton, Pagination } from "@/components/TableTools";
import { EmptyState, ErrorState, LoadingRows } from "@/components/States";

export function ProductTeamsPage() {
  const { get, set } = useSearchState();
  const tab = get("tab", "teams");
  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-2xl font-semibold">Product teams</h1>
        <p className="text-sm text-muted-foreground">
          Say which AEM pages belong to which product team. This drives “Adoption by product” and the Product team column.
        </p>
      </div>
      <Tabs value={tab} onValueChange={(v) => set({ tab: v })}>
        <TabsList>
          <TabsTrigger value="teams">Teams</TabsTrigger>
          <TabsTrigger value="unassigned">Unassigned pages</TabsTrigger>
        </TabsList>
        <TabsContent value="teams">
          <TeamsTab />
        </TabsContent>
        <TabsContent value="unassigned">
          <UnassignedTab />
        </TabsContent>
      </Tabs>
    </div>
  );
}

function useInvalidateTeams() {
  const client = useQueryClient();
  return () => {
    client.invalidateQueries({ queryKey: ["teams"] });
    client.invalidateQueries({ queryKey: ["team-pages"] });
    client.invalidateQueries({ queryKey: ["all-pages"] });
    client.invalidateQueries({ queryKey: ["products"] });
    client.invalidateQueries({ queryKey: ["pages"] });
    client.invalidateQueries({ queryKey: ["stats"] });
  };
}

function TeamsTab() {
  const teams = useQuery({ queryKey: ["teams"], queryFn: () => api.get<ProductTeam[]>("/api/product-teams") });
  const [editing, setEditing] = useState<ProductTeam | "new" | null>(null);
  const [managing, setManaging] = useState<ProductTeam | null>(null);
  const invalidate = useInvalidateTeams();
  const remove = useMutation({ mutationFn: (id: number) => api.delete(`/api/product-teams/${id}`), onSuccess: invalidate });

  return (
    <Card>
      <CardContent className="space-y-3">
        <div className="flex items-center justify-between gap-2">
          <Button onClick={() => setEditing("new")}>
            <Plus /> New team
          </Button>
          <ExportButton url="/api/product-teams" />
        </div>
        {teams.isLoading ? (
          <LoadingRows />
        ) : teams.isError ? (
          <ErrorState error={teams.error} onRetry={() => teams.refetch()} />
        ) : !teams.data?.length ? (
          <EmptyState title="No product teams yet">Add a team, then choose its pages.</EmptyState>
        ) : (
          <Table>
            <TableHeader>
              <TableRow className="hover:bg-transparent">
                <TableHead>Team</TableHead>
                <TableHead>Description</TableHead>
                <TableHead className="text-right">Pages</TableHead>
                <TableHead>Last updated</TableHead>
                <TableHead className="w-0" />
              </TableRow>
            </TableHeader>
            <TableBody>
              {teams.data.map((team) => (
                <TableRow key={team.id}>
                  <TableCell className="font-medium text-heading">{team.name}</TableCell>
                  <TableCell className="max-w-md truncate text-muted-foreground">{team.description ?? "—"}</TableCell>
                  <TableCell className="text-right tabular-nums">{formatNumber(team.pageCount)}</TableCell>
                  <TableCell>{formatDate(team.updatedAt)}</TableCell>
                  <TableCell>
                    <div className="flex justify-end gap-1">
                      <Button variant="outline" size="sm" onClick={() => setManaging(team)}>
                        <FolderTree /> Pages
                      </Button>
                      <Button variant="ghost" size="icon" aria-label={`Edit ${team.name}`} onClick={() => setEditing(team)}>
                        <Pencil />
                      </Button>
                      <AlertDialog>
                        <AlertDialogTrigger asChild>
                          <Button variant="ghost" size="icon" aria-label={`Delete ${team.name}`}>
                            <Trash2 />
                          </Button>
                        </AlertDialogTrigger>
                        <AlertDialogContent>
                          <AlertDialogHeader>
                            <AlertDialogTitle>Delete {team.name}?</AlertDialogTitle>
                            <AlertDialogDescription>
                              Its {team.pageCount} pages will show as “Unassigned”. Usage data is not affected.
                            </AlertDialogDescription>
                          </AlertDialogHeader>
                          <AlertDialogFooter>
                            <AlertDialogCancel>Cancel</AlertDialogCancel>
                            <AlertDialogAction onClick={() => remove.mutate(team.id)}>Delete team</AlertDialogAction>
                          </AlertDialogFooter>
                        </AlertDialogContent>
                      </AlertDialog>
                    </div>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </CardContent>
      {editing && <TeamDialog team={editing === "new" ? null : editing} onClose={() => setEditing(null)} />}
      {managing && <TeamPagesSheet team={managing} onClose={() => setManaging(null)} />}
    </Card>
  );
}

function TeamDialog({ team, onClose }: { team: ProductTeam | null; onClose: () => void }) {
  const [name, setName] = useState(team?.name ?? "");
  const [description, setDescription] = useState(team?.description ?? "");
  const invalidate = useInvalidateTeams();
  const save = useMutation({
    mutationFn: () =>
      team ? api.put(`/api/product-teams/${team.id}`, { name, description }) : api.post("/api/product-teams", { name, description }),
    onSuccess: () => {
      invalidate();
      onClose();
    },
  });
  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <form
          className="grid gap-4"
          onSubmit={(e) => {
            e.preventDefault();
            save.mutate();
          }}
        >
          <DialogHeader>
            <DialogTitle>{team ? "Edit team" : "New product team"}</DialogTitle>
            <DialogDescription>Teams group pages for the “Adoption by product” chart.</DialogDescription>
          </DialogHeader>
          <div className="grid gap-2">
            <Label htmlFor="team-name">Name</Label>
            <Input id="team-name" value={name} onChange={(e) => setName(e.target.value)} required maxLength={120} autoFocus />
          </div>
          <div className="grid gap-2">
            <Label htmlFor="team-description">Description (optional)</Label>
            <Textarea id="team-description" value={description} onChange={(e) => setDescription(e.target.value)} maxLength={1000} />
          </div>
          {save.isError && <p className="text-sm text-destructive">{(save.error as Error).message}</p>}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={onClose}>
              Cancel
            </Button>
            <Button type="submit" disabled={!name.trim() || save.isPending}>
              {team ? "Save" : "Create team"}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
}

function TeamPagesSheet({ team, onClose }: { team: ProductTeam; onClose: () => void }) {
  const url = `/api/product-teams/${team.id}/pages`;
  const assignments = useQuery({ queryKey: ["team-pages", team.id], queryFn: () => api.get<TeamAssignment[]>(url) });
  const invalidate = useInvalidateTeams();
  const add = useMutation({ mutationFn: (body: { pageId?: number; pathPrefix?: string }) => api.post(url, body), onSuccess: invalidate });
  const remove = useMutation({ mutationFn: (id: number) => api.delete(`${url}/${id}`), onSuccess: invalidate });
  const [prefix, setPrefix] = useState("");
  const [search, setSearch] = useState("");
  const term = useDebounced(search.trim(), 250);
  const results = useQuery({
    queryKey: ["all-pages", "search", term],
    queryFn: () => api.get<Paged<PageRow>>(`/api/pages${qs({ q: term, size: 8 })}`),
    enabled: term.length >= 2,
  });

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <SheetContent>
        <DialogHeader>
          <DialogTitle>{team.name}: pages</DialogTitle>
          <DialogDescription>Add single pages, or a path to include every page under it.</DialogDescription>
        </DialogHeader>

        <div className="space-y-2">
          <Label htmlFor="page-search">Add a page</Label>
          <div className="relative">
            <Search className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
            <Input id="page-search" className="pl-8" placeholder="Search by page title or path" value={search} onChange={(e) => setSearch(e.target.value)} />
          </div>
          {term.length >= 2 && (
            <ul className="max-h-56 divide-y overflow-y-auto rounded-md border">
              {results.data?.items.length === 0 && <li className="p-3 text-sm text-muted-foreground">No pages match</li>}
              {results.data?.items.map((p) => (
                <li key={p.id} className="flex items-center justify-between gap-2 p-2 text-sm">
                  <div className="min-w-0">
                    <div className="truncate font-medium text-heading">{p.title ?? p.path}</div>
                    <div className="truncate text-xs text-muted-foreground">
                      {p.path} {p.productTeam && <>· now in {p.productTeam}</>}
                    </div>
                  </div>
                  <Button size="sm" variant="outline" disabled={add.isPending} onClick={() => add.mutate({ pageId: p.id })}>
                    Add
                  </Button>
                </li>
              ))}
            </ul>
          )}
        </div>

        <form
          className="space-y-2"
          onSubmit={(e) => {
            e.preventDefault();
            add.mutate({ pathPrefix: prefix }, { onSuccess: () => setPrefix("") });
          }}
        >
          <Label htmlFor="path-prefix">Add every page under a path</Label>
          <div className="flex gap-2">
            <Input id="path-prefix" placeholder="/content/site/en/login" value={prefix} onChange={(e) => setPrefix(e.target.value)} />
            <Button type="submit" variant="outline" disabled={!prefix.trim().startsWith("/") || add.isPending}>
              Add path
            </Button>
          </div>
        </form>
        {add.isError && <p className="text-sm text-destructive">{(add.error as Error).message}</p>}

        <div className="flex min-h-0 flex-1 flex-col gap-2">
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-semibold">Assigned ({assignments.data?.length ?? 0})</h3>
            <ExportButton url={url} label="CSV" />
          </div>
          <ul className="min-h-0 flex-1 divide-y overflow-y-auto rounded-md border">
            {assignments.data?.length === 0 && <li className="p-3 text-sm text-muted-foreground">No pages yet.</li>}
            {assignments.data?.map((a) => (
              <li key={a.id} className="flex items-center justify-between gap-2 p-2 text-sm">
                <div className="min-w-0">
                  <div className="truncate font-medium text-heading">
                    {a.pathPrefix ? (
                      <span className="inline-flex items-center gap-2">
                        {a.path}/… <Badge variant="secondary">{a.pageCount} pages</Badge>
                      </span>
                    ) : (
                      a.title ?? a.path
                    )}
                  </div>
                  {!a.pathPrefix && <div className="truncate text-xs text-muted-foreground">{a.path}</div>}
                </div>
                <Button variant="ghost" size="icon" aria-label={`Remove ${a.path}`} onClick={() => remove.mutate(a.id)}>
                  <X />
                </Button>
              </li>
            ))}
          </ul>
        </div>
      </SheetContent>
    </Dialog>
  );
}

function UnassignedTab() {
  const { get, set } = useSearchState();
  const page = Number(get("page", "0"));
  const q = get("q");
  const url = `/api/pages${qs({ unassigned: true, q })}`;
  const pages = useQuery({
    queryKey: ["all-pages", url, page],
    queryFn: () => api.get<Paged<PageRow>>(`${url}&page=${page}&size=25`),
    placeholderData: keepPreviousData,
  });
  const teams = useQuery({ queryKey: ["teams"], queryFn: () => api.get<ProductTeam[]>("/api/product-teams") });
  const invalidate = useInvalidateTeams();
  const assign = useMutation({
    mutationFn: ({ teamId, pageId }: { teamId: number; pageId: number }) => api.post(`/api/product-teams/${teamId}/pages`, { pageId }),
    onSuccess: invalidate,
  });

  return (
    <Card>
      <CardContent className="space-y-3">
        <div className="flex items-center justify-between gap-2">
          <div className="relative w-72">
            <Search className="pointer-events-none absolute top-1/2 left-2.5 size-4 -translate-y-1/2 text-muted-foreground" />
            <Input className="pl-8" placeholder="Filter by title or path" defaultValue={q} onKeyDown={(e) => e.key === "Enter" && set({ q: e.currentTarget.value })} />
          </div>
          <ExportButton url={url} />
        </div>
        {pages.isLoading ? (
          <LoadingRows />
        ) : pages.isError ? (
          <ErrorState error={pages.error} onRetry={() => pages.refetch()} />
        ) : !pages.data?.items.length ? (
          <EmptyState title="Every scanned page has a team" />
        ) : (
          <>
            <Table>
              <TableHeader>
                <TableRow className="hover:bg-transparent">
                  <TableHead>Page</TableHead>
                  <TableHead>Kind</TableHead>
                  <TableHead>Language</TableHead>
                  <TableHead>Last modified</TableHead>
                  <TableHead className="w-0" />
                </TableRow>
              </TableHeader>
              <TableBody>
                {pages.data.items.map((p) => (
                  <TableRow key={p.id}>
                    <TableCell>
                      <div className="font-medium text-heading">{p.title ?? p.path}</div>
                      <div className="text-xs text-muted-foreground">{p.path}</div>
                    </TableCell>
                    <TableCell className="capitalize">{p.kind.replace("-", " ")}</TableCell>
                    <TableCell>{p.language ?? "—"}</TableCell>
                    <TableCell>{formatDate(p.lastModified)}</TableCell>
                    <TableCell>
                      <DropdownMenu>
                        <DropdownMenuTrigger asChild>
                          <Button variant="outline" size="sm" disabled={!teams.data?.length}>
                            Assign to…
                          </Button>
                        </DropdownMenuTrigger>
                        <DropdownMenuContent align="end">
                          {teams.data?.map((t) => (
                            <DropdownMenuItem key={t.id} onSelect={() => assign.mutate({ teamId: t.id, pageId: p.id })}>
                              {t.name}
                            </DropdownMenuItem>
                          ))}
                        </DropdownMenuContent>
                      </DropdownMenu>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
            <Pagination page={pages.data.page} size={pages.data.size} total={pages.data.total} onPage={(p) => set({ page: String(p) }, false)} />
          </>
        )}
      </CardContent>
    </Card>
  );
}
