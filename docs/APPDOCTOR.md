# AppDoctor gate — mandatory checks

**Always check this before every commit and every APK build.**
Reference: <https://appdoctor.pages.dev/> (browser-side scanners — project
scan, hardcoded API key checker, testing readiness checker). Their logic runs
in the browser on files you select, so for this Android/Kotlin repo we mirror
the same categories with a local, runnable script:

```powershell
.\appdoctor-check.ps1            # static checks + tests + lint + build
.\appdoctor-check.ps1 -SkipBuild # static checks only (fast pre-commit pass)
```

CI (`.github/workflows/android.yml`) enforces the test/lint/build steps on
every pull request. A red gate means: fix it, don't commit around it.

## The checklist

### 1. No hardcoded credentials (AppDoctor: hardcoded API key checker)

No credential-shaped literals anywhere in source (`app/src`, `supabase/`,
`simulator/`, build files, CI):

- private-key markers, `sk-…`, `ghp_…`, `AKIA…` tokens
- Supabase publishable/secret keys (`sb_publishable_…`, `sb_secret_…`)
- JWTs (`eyJ…`)
- `api_key` / `password` / `secret` / `token` assignments with literal values

Where secrets actually live:

| Secret | Local home (gitignored) | CI home |
|---|---|---|
| Supabase publishable anon key | `local.properties` → `supabase.anon.key=…` (exposed as `BuildConfig.SUPABASE_ANON_KEY`) | Repo secret `SUPABASE_ANON_KEY` |
| Signing keystore + passwords | `keystore.properties`, `/signing/` | — (CI falls back to debug key) |
| Supabase **service** key | **Never in the app.** Edge Function secrets only (`supabase secrets set`) | — |

Rule of thumb: if a scanner flags a string, it does not ship in source —
move it to `local.properties` / a CI secret / an Edge Function secret.
Findings must never print the matched value; `appdoctor-check.ps1` reports
file:line only.

### 2. No tracked secret files

`git ls-files` must never contain: `keystore.properties`, `local.properties`,
`.env`, `*.jks`, or anything under `/signing/`. All are in `.gitignore`;
placeholders, if ever needed, belong in `.env.example` with dummy values.

### 3. Testing readiness (AppDoctor: testing readiness checker)

- JUnit tests live in `app/src/test` and are run by
  `:app:testDebugUnitTest` locally **and** in CI on every PR.
- No skipped/focused tests: no `@Ignore`, no `@Disabled`.
- Lint runs in the same CI job: `:app:lintDebug`.
- New protocol/analytics logic ships with unit tests covering the happy path
  and the regression that motivated it.

### 4. Build gate

```powershell
$env:ANDROID_HOME='C:\Users\krish\AppData\Local\Android\Sdk'
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleRelease --no-daemon
```

All three must be green before an APK is copied anywhere or pushed.

## One-time setup

1. Add `supabase.anon.key=<publishable anon key>` to `local.properties`
   (already gitignored). Without it the app builds but sync calls fail.
2. GitHub repo → Settings → Secrets and variables → Actions → add secret
   `SUPABASE_ANON_KEY` with the same value so CI-built APKs can sync.
3. Run `.\appdoctor-check.ps1` once and confirm `AppDoctor gate PASSED`.
