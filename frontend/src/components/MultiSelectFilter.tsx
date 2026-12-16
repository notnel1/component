import { ChevronDown } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Badge } from "@/components/ui/badge";

/** A filter button that opens a checkbox list (Repository, Type, Format). */
export function MultiSelectFilter({
  label, options, selected, onChange,
}: {
  label: string;
  options: string[];
  selected: string[];
  onChange: (values: string[]) => void;
}) {
  const toggle = (value: string, checked: boolean) =>
    onChange(checked ? [...selected, value] : selected.filter((v) => v !== value));

  return (
    <Popover>
      <PopoverTrigger asChild>
        <Button variant="outline" size="sm" className="border-dashed">
          {label}
          {selected.length > 0 && <Badge className="rounded-sm px-1.5">{selected.length}</Badge>}
          <ChevronDown className="opacity-60" />
        </Button>
      </PopoverTrigger>
      <PopoverContent className="w-60 p-2">
        {options.length === 0 && <p className="p-2 text-sm text-muted-foreground">Nothing to filter yet</p>}
        <div className="max-h-72 space-y-1 overflow-y-auto">
          {options.map((option) => {
            const id = `${label}-${option}`;
            return (
              <label key={option} htmlFor={id} className="flex cursor-pointer items-center gap-2 rounded-sm px-2 py-1.5 text-sm hover:bg-muted">
                <Checkbox id={id} checked={selected.includes(option)} onCheckedChange={(c) => toggle(option, c === true)} />
                <span className="truncate">{option}</span>
              </label>
            );
          })}
        </div>
        {selected.length > 0 && (
          <Button variant="ghost" size="sm" className="mt-1 w-full" onClick={() => onChange([])}>
            Clear
          </Button>
        )}
      </PopoverContent>
    </Popover>
  );
}
