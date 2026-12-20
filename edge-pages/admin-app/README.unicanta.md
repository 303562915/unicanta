# UniCanta Admin (KOI-UI)

This folder contains the official KOI-UI Vue 3 application adapted for the UniCanta Edge admin console.

## Local development

```powershell
corepack pnpm install --frozen-lockfile
corepack pnpm dev -- --host 127.0.0.1
```

Open `http://127.0.0.1:5730/admin.html#/login`.

## Build

CI builds this project and assembles the generated `dist/` into `edge-pages/.pages-dist/`, preserving the existing public assets and Cloudflare Pages Functions. The app uses the same-origin `/api/v1/admin/*` endpoints with the session token in `sessionStorage` and `X-Admin-Token` request header.

The upstream KOI-UI license is in `LICENSE`.
