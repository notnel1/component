export interface Paged<T> {
  items: T[];
  total: number;
  page: number;
  size: number;
}

export interface ComponentRow {
  key: string;
  name: string;
  type: string | null;
  format: string | null;
  lastModified: string | null;
  deletedAt: string | null;
  count: number;
  pages: number;
  repositories: string;
}

export interface Suggestion {
  key: string;
  name: string;
  type: string | null;
  count: number;
}

export interface Summary {
  total: number;
  used: number;
  unused: number;
  instances: number;
}

export interface Filters {
  repositories: string[];
  types: string[];
  formats: string[];
  environments: string[];
}

export interface ComponentDetail {
  key: string;
  name: string;
  description: string | null;
  type: string | null;
  format: string | null;
  created: string | null;
  lastUpdated: string | null;
  deletedAt: string | null;
  repositories: { name: string; url: string; path: string }[];
  parentChains: { instances: number; components: { key: string; name: string }[] }[];
}

export interface ComponentStats {
  instances: number;
  pages: number;
  products: number;
  parents: number;
}

export interface Trend {
  unit: "week" | "month";
  points: { period: string; instances: number; pages: number }[];
  firstScan: string | null;
}

export interface ProductUsage {
  product: string;
  instances: number;
  pages: number;
}

export interface PageUsage {
  name: string;
  path: string;
  kind: string;
  status: string;
  productTeam: string;
  environment: string;
  language: string | null;
  lastModified: string | null;
  count: number;
  aemUrl: string;
}

export interface ParentUsage {
  key: string;
  name: string;
  type: string | null;
  repositories: string;
  environment: string;
  lastModified: string | null;
  instances: number;
}

export interface ChildUsage {
  key: string;
  name: string;
  type: string | null;
  instances: number;
  pages: number;
}

export interface ProductTeam {
  id: number;
  name: string;
  description: string | null;
  updatedAt: string;
  pageCount: number;
}

export interface TeamAssignment {
  id: number;
  pageId: number | null;
  pathPrefix: string | null;
  path: string;
  title: string | null;
  pageCount: number;
  addedBy: string | null;
  addedAt: string;
}

export interface PageRow {
  id: number;
  path: string;
  title: string | null;
  kind: string;
  environment: string;
  language: string | null;
  lastModified: string | null;
  productTeam: string | null;
}

export interface ScanRun {
  id: number;
  trigger: "push" | "nightly" | "manual";
  startedBy: string | null;
  startedAt: string;
  finishedAt: string | null;
  durationSeconds: number | null;
  status: "running" | "succeeded" | "failed" | "stopped";
  stopRequested: boolean;
  pagesTotal: number | null;
  pagesScanned: number;
  error: string | null;
  environment: string;
}

export interface CurrentScan {
  running: ScanRun | null;
  lastScan: ScanRun | null;
  lastSuccessAt: string | null;
}

export interface UnmatchedId {
  componentId: string;
  instances: number;
  pages: number;
  lastSeen: string;
}

export interface Me {
  name: string;
  email: string | null;
  ssoEnabled: boolean;
  /** With SSO on: false means people can view without signing in. */
  enableLogin: boolean;
  signedIn: boolean;
  aemAuthorUrl: string;
}
