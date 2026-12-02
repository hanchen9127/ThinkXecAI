# ADR 072: The app containers are always built from the working tree

- **Status:** Accepted, 2026-12-02

## Context

ADR 062 runs the backend and frontend in Docker on request with `docker compose --profile app up -d --build`, and accepts as a trade-off that a code change needs `--build`. Both services were also `restart: unless-stopped`.

In practice that let a stack run code weeks older than the working tree, with nothing to show it: the backend container was found serving an image built before schema migrations existed, so it lacked endpoints the frontend called, while `/health` answered `ok`. Two paths lead there. `docker compose up` without `--build` starts whatever image was built last, because Compose does not compare an image with its sources. And Docker restarts containers with an `unless-stopped` policy when it starts itself, on their existing images, without Compose taking part.

## Options considered

- **Building:** `pull_policy: build`, so every `up` builds the app images first (Docker's layer cache makes an unchanged build take seconds); or keep relying on `--build` being typed.
- **Restarting:** `restart: "no"` for the two app services, so after Docker or the machine restarts they stay down until the next `up`; or keep `unless-stopped`, which brings old images back.
- **Showing the build:** stamp each image with the git commit and show it in `/health`, the log, and the UI. Compose cannot run `git`, and the build context has no `.git`, so it needs an extra step on every run or larger builds.

## Decision

`backend` and `frontend` get `pull_policy: build` and `restart: "no"`. `postgres` keeps `restart: unless-stopped`, so the database still comes back with Docker. The command becomes `docker compose --profile app up -d`; `--build` is still accepted and changes nothing. A plain `docker compose up`, and so CI, still starts only PostgreSQL. No build stamp.

This replaces ADR 062's first trade-off ("a code change needs `--build`"); the rest of ADR 062 stands.

Owner, 2026-12-02.

## Trade-offs

- Every `up` of the app runs both image builds; with nothing changed they are cached and take seconds, and after a change only the changed steps rebuild.
- After a reboot or a Docker restart the application is down until `docker compose --profile app up -d` is run again; the database is up.
- A container that exits, for example a backend refused at startup, is not restarted in a loop; its logs say why.
