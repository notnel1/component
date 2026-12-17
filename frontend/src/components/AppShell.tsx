import { NavLink, Outlet } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { LayoutGrid, LogIn, Loader2, LogOut, RefreshCw, Users } from "lucide-react";
import { api, SIGN_IN_URL } from "@/lib/api";
import type { CurrentScan, Me } from "@/lib/types";
import { timeAgo } from "@/lib/format";
import { cn } from "@/lib/utils";

const nav = [
  { to: "/", label: "Dashboard", icon: LayoutGrid, end: true },
  { to: "/product-teams", label: "Product teams", icon: Users, end: false },
  { to: "/scans", label: "Scan history", icon: RefreshCw, end: false },
];

export function AppShell() {
  const me = useQuery({ queryKey: ["me"], queryFn: () => api.get<Me>("/api/me"), staleTime: Infinity });
  const scan = useQuery({
    queryKey: ["scans", "current"],
    queryFn: () => api.get<CurrentScan>("/api/scans/current"),
    refetchInterval: (q) => (q.state.data?.running ? 5000 : 60000),
  });

  return (
    <div className="min-h-screen">
      <header className="sticky top-0 z-40 border-b bg-background/95 backdrop-blur">
        <div className="mx-auto flex h-14 max-w-[1440px] items-center gap-6 px-6">
          <NavLink to="/" className="flex items-center gap-2 font-semibold text-heading">
            <img src="/favicon.svg" alt="" className="size-6" />
            Component Report
          </NavLink>
          <nav className="flex items-center gap-1">
            {nav.map(({ to, label, icon: Icon, end }) => (
              <NavLink
                key={to}
                to={to}
                end={end}
                className={({ isActive }) =>
                  cn(
                    "inline-flex items-center gap-2 rounded-md px-3 py-1.5 text-sm font-medium text-muted-foreground hover:bg-muted hover:text-heading",
                    isActive && "bg-accent text-accent-foreground hover:bg-accent hover:text-accent-foreground",
                  )
                }
              >
                <Icon className="size-4" />
                {label}
              </NavLink>
            ))}
          </nav>
          <div className="ml-auto flex items-center gap-4 text-sm text-muted-foreground">
            {scan.data?.running ? (
              <span className="inline-flex items-center gap-1.5 text-primary-strong">
                <Loader2 className="size-4 animate-spin" /> Scanning…
              </span>
            ) : (
              <span title={scan.data?.lastSuccessAt ?? undefined}>Data as of {timeAgo(scan.data?.lastSuccessAt)}</span>
            )}
            {me.data?.ssoEnabled && !me.data.signedIn && (
              <a href={SIGN_IN_URL} className="inline-flex items-center gap-1.5 font-medium hover:text-heading">
                <LogIn className="size-4" /> Sign in
              </a>
            )}
            {me.data && (!me.data.ssoEnabled || me.data.signedIn) && (
              <span className="hidden items-center gap-2 md:inline-flex">
                <span className="font-medium text-heading">{me.data.name}</span>
                {me.data.ssoEnabled && (
                  <form method="post" action="/logout">
                    <input type="hidden" name="_csrf" value={readCsrf()} />
                    <button type="submit" className="inline-flex items-center hover:text-heading" title="Sign out">
                      <LogOut className="size-4" />
                    </button>
                  </form>
                )}
              </span>
            )}
          </div>
        </div>
      </header>
      <main className="mx-auto max-w-[1440px] px-6 py-6">
        <Outlet />
      </main>
    </div>
  );
}

function readCsrf() {
  const cookie = document.cookie.split("; ").find((c) => c.startsWith("XSRF-TOKEN="));
  return cookie ? decodeURIComponent(cookie.split("=")[1]) : "";
}
