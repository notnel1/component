import { ArrowDown, ArrowUp, ArrowUpDown, ChevronLeft, ChevronRight, Download } from "lucide-react";
import { Button } from "@/components/ui/button";
import { TableHead } from "@/components/ui/table";
import { cn } from "@/lib/utils";

/** A table header you can click to sort by that column. */
export function SortableHead({
  label, column, sort, dir, onSort, className,
}: {
  label: string;
  column: string;
  sort: string;
  dir: string;
  onSort: (column: string, dir: string) => void;
  className?: string;
}) {
  const active = sort === column;
  const Icon = !active ? ArrowUpDown : dir === "asc" ? ArrowUp : ArrowDown;
  return (
    <TableHead className={className} aria-sort={active ? (dir === "asc" ? "ascending" : "descending") : "none"}>
      <button
        type="button"
        className={cn("inline-flex items-center gap-1 hover:text-primary-strong", className?.includes("text-right") && "ml-auto")}
        onClick={() => onSort(column, active && dir === "desc" ? "asc" : "desc")}
      >
        {label}
        <Icon className={cn("size-3.5", active ? "text-primary-strong" : "text-muted-foreground/60")} />
      </button>
    </TableHead>
  );
}

export function Pagination({
  page, size, total, onPage,
}: {
  page: number;
  size: number;
  total: number;
  onPage: (page: number) => void;
}) {
  const pages = Math.max(1, Math.ceil(total / size));
  const from = total === 0 ? 0 : page * size + 1;
  const to = Math.min(total, (page + 1) * size);
  return (
    <div className="flex items-center justify-between gap-4 px-1 pt-3 text-sm text-muted-foreground">
      <span>
        {from}–{to} of {total}
      </span>
      <div className="flex items-center gap-2">
        <Button variant="outline" size="sm" disabled={page === 0} onClick={() => onPage(page - 1)}>
          <ChevronLeft /> Previous
        </Button>
        <span>
          Page {page + 1} of {pages}
        </span>
        <Button variant="outline" size="sm" disabled={page + 1 >= pages} onClick={() => onPage(page + 1)}>
          Next <ChevronRight />
        </Button>
      </div>
    </div>
  );
}

/** Downloads the same rows as the table (all pages, current filters) as a CSV file. */
export function ExportButton({ url, label = "Export CSV" }: { url: string; label?: string }) {
  const href = url + (url.includes("?") ? "&" : "?") + "output=csv";
  return (
    <Button variant="outline" size="sm" asChild>
      <a href={href} download>
        <Download /> {label}
      </a>
    </Button>
  );
}
