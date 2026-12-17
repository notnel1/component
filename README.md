# Component Report

Shows how often each design-system component is used on AEM pages, and which components are unused.

- **Frontend:** React 19 + Vite + TypeScript + Tailwind with shadcn-style components (`frontend/`)
- **Backend:** Spring Boot 4 on Java 21, Postgres, Flyway (`backend/`)
- **Hosting:** one Docker image serves the React app and the API. Kubernetes manifests in `deploy/k8s`, CI in `.github/workflows/ci.yml`.

## How it works

1. **GitHub sync.** For each repo in `GITHUB_REPOSITORIES`, the app downloads the default branch and finds component declarations (see below). Created and updated dates come from the commit history of each component's folder.
2. **AEM scan.** QueryBuilder lists every `cq:Page` under `/content` and `/conf` (drafts, unpublished, published, Experience Fragments and template structures). For each page it reads `jcr:content.infinity.json` and collects every node that has a `componentId` property. Nesting comes from the JCR tree, so a component inside another component is recorded with its full parent chain.
3. **Snapshot.** Each successful scan stores one count per component, which drives the "Usage over time" chart.
4. **Triggers.** A scan runs nightly at 2:00 AM New York time, on a push to any listed repo (the GitHub webhook, debounced by 10 minutes), and from the **Run scan** button on the Scan history page. Only one scan runs at a time, and **Stop** ends it.

Deleted components (no longer in any repo) keep their history but drop out of counts. AEM component ids that match no GitHub component are listed at `/api/components/unmatched`.

## How components are detected in GitHub

A component is a folder with a file that declares a `componentId`. Any of these forms work:

```ts
HeadlineText.componentId = 'headline-text';
static componentId = "headline-text";
export const componentId = 'headline-text';
{ "componentId": "headline-text" }      // e.g. meta.json next to the component
```

These fields are read the same way from any file in that folder:

| Field | Values | Used for |
|---|---|---|
| `componentType` | Atom, Molecule, Organism | Type filter and badge |
| `componentFormat` | Omni-Channel, React Legacy, HTL Legacy | Format filter and badge |
| `componentName` | free text (optional) | Display name. Falls back to the folder or file name. |
| `componentDescription` | free text (optional) | Shown on the detail page |

The `componentId` must equal the `componentId` property that authors' components write into AEM.

## Run it locally

Needs Docker, Java 21, Maven and Node 22.

```bash
docker compose up -d db                      # Postgres on localhost:5432

cd backend
cp ../.env.example ../.env.local             # fill in AEM and GitHub values
set -a; source ../.env.local; set +a
SPRING_PROFILES_ACTIVE=local mvn spring-boot:run   # API on :8080, no SSO

cd ../frontend
npm install
npm run dev                                   # app on http://localhost:5173, proxies /api to :8080
```

Or run the whole image: `docker compose up --build` and open http://localhost:8080.

The `local` profile turns off SSO and the nightly scan. For a quick AEM test you can put a developer token from the AEM Developer Console in `AEM_STATIC_TOKEN` instead of the technical account values.

## Settings

Everything is set by environment variables. In Kubernetes, the non-secret ones are in `deploy/k8s/base/config.env` and the secret ones go in a Secret named `component-report-secrets`.

| Variable | Secret | Default | What it is |
|---|---|---|---|
| `DB_URL` | yes | `jdbc:postgresql://localhost:5432/component_report` | Postgres JDBC URL (RDS in AWS) |
| `DB_USERNAME`, `DB_PASSWORD` | yes | `component_report` | Postgres login |
| `SSO_ENABLED` | | `true` | Turn company SSO on or off |
| `SSO_ENABLE_LOGIN` | | `true` | With SSO on: `true` makes everyone sign in before seeing anything; `false` lets anyone view, and asks for sign-in only to make changes (start a scan, edit product teams) |
| `SSO_ISSUER_URI` | yes | | OpenID Connect issuer, e.g. `https://login.microsoftonline.com/<tenant>/v2.0` or your Okta URL |
| `SSO_CLIENT_ID`, `SSO_CLIENT_SECRET` | yes | | The registered SSO app. Redirect URI: `https://<host>/login/oauth2/code/sso` |
| `AEM_AUTHOR_URL` | | | AEM author, e.g. `https://author-p123-e456.adobeaemcloud.com` |
| `AEM_ENVIRONMENT` | | `prod` | Label stored with each page |
| `AEM_IMS_TOKEN_URL` | | `https://ims-na1.adobelogin.com/ims/token/v3` | Adobe IMS token endpoint |
| `AEM_CLIENT_ID`, `AEM_CLIENT_SECRET` | yes | | AEM technical account (OAuth server-to-server) |
| `AEM_SCOPES` | | | Scopes from the Adobe Developer Console credential |
| `AEM_STATIC_TOKEN` | yes | | Optional. A bearer token used instead of the technical account (local testing only) |
| `AEM_ROOT_PATHS` | | `/content,/conf` | Where to look for pages |
| `AEM_COMPONENT_ID_PROPERTY` | | `componentId` | The node property that holds the id |
| `AEM_PARALLEL_REQUESTS` | | `8` | Pages fetched at once |
| `GITHUB_TOKEN` | yes | | Token with read access to the component repos (contents + metadata) |
| `GITHUB_WEBHOOK_SECRET` | yes | | Secret set on the GitHub webhook |
| `GITHUB_REPOSITORIES` | | | Comma-separated `owner/repo` list |
| `GITHUB_INCLUDE_PATHS` | | | Optional comma-separated folders to limit the search, e.g. `src/components` |
| `GITHUB_API_URL` | | `https://api.github.com` | Change for GitHub Enterprise Server |
| `SCAN_NIGHTLY_ENABLED`, `SCAN_NIGHTLY_CRON`, `SCAN_TIME_ZONE` | | `true`, `0 0 2 * * *`, `America/New_York` | Nightly scan |
| `SCAN_PUSH_DEBOUNCE_SECONDS` | | `600` | Wait after a push before scanning, so a burst of pushes runs one scan |

## Connect AEM (technical account)

1. In the Adobe Developer Console, create a project, add the **AEM** API and choose **OAuth Server-to-Server**. Copy the client id, client secret and scopes into the settings above.
2. In AEM, give the technical account's user read access to `/content` and `/conf` (for example by adding it to a group with read permissions).
3. Run a scan from the Scan history page. Pages, instances and any unknown ids show up after it finishes.

## Connect the GitHub webhook

On each component repo (or the organization), the webhook should point to `https://<host>/api/webhooks/github`, content type `application/json`, with the same secret as `GITHUB_WEBHOOK_SECRET`, and only the **push** event. Pushes to other branches than the default are ignored.

## Deploy

- `docker build -t component-report .` builds the single image (frontend, then backend, then a small Java 21 runtime).
- `deploy/k8s/overlays/{dev,staging,prod}` are the three copies of the app. Each gets its own namespace, ingress host and Postgres database. Replace `example.com`, the ECR registry and the ingress annotations with your own values.
- Keep **one replica**. Scans run inside the app, and two pods would scan twice.
- The CI workflow tests every pull request. A push to `main` builds the image, pushes it to ECR and deploys to dev. Staging and prod deploy from **Actions > CI > Run workflow**. The settings it needs are listed at the top of `ci.yml`.

## API notes

- Every table has a CSV download. Add `output=csv` to the same request the table uses (`format` is already the component-format filter).
- Health checks: `/actuator/health/liveness` and `/actuator/health/readiness`.
- Main endpoints: `/api/components`, `/api/summary`, `/api/filters`, `/api/components/{id}` (+ `/stats`, `/trend`, `/products`, `/pages`, `/parents`, `/children`), `/api/product-teams`, `/api/pages`, `/api/scans`.

## Tests

```bash
cd backend && mvn verify          # parser, usage counting, nesting chain, GitHub extraction, webhook signature, CSV
cd frontend && npm run build      # type check + production build
```
