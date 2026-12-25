# TAIGA Games

Standalone Android app housing all TAIGA games so the main `TAIGA` app stays lightweight, featuring a **real OpenGL ES 3.0 3D engine** for Pool 3D and sharing the exact same Firebase Firestore collections as `TAIGA`.

## Games Included
- **Pool 3D (OpenGL ES 3.0)** — Tournament bar-box table, Blinn-Phong lit felt and walnut rails, quaternion-rolling textured 3D billiard spheres, jump-aware contact shadows, tapered 3D cue stick with pullback/strike animation, orbit/pinch 3D camera, 8-Ball & 2–5P Cutthroat, jump/rail/fly presets, smooth ball-in-hand drag, async Firestore multiplayer with deterministic shot replay, and spectating.
- **Hand Cricket** — Same-phone 2P, online 1v1/2v2 rooms, 3P/4P tournaments with custom overs/wickets/playoff formats, live spectating, and past tournaments.
- **Ludo** — Full engine (fixed unplayable-6 turn pass, stack capture, safe squares), pass-and-play & live Firestore multiplayer with spectating.
- **Dots & Boxes** — 4×4 to 7×7 boards, async Firestore multiplayer, delete voting, spectating, and majority-rule stats.
- **Daily Word** — Daily word puzzle synced with the shared Firestore scoreboard.
- **Signal Room** — Bayesian reasoning lab and probability game.

## Firebase Setup
Place the shared `google-services.json` into `app/google-services.json` (with `app.taiga.games` registered as an Android app in the same Firebase project). All Firestore collection names match `TAIGA` (`pool3d`, `handlive`, `handtour`, `dotsboxes`, `dailyword`, `ludo_live`).

The app also builds and runs offline in local/pass-and-play mode without `google-services.json`.

## Architecture
- `app.taiga.games.engine3d` — Pure-Kotlin 3D math (`Mat4`, `Vec3`, `Quat`, camera orbit/projection), procedural meshes (table, bevelled rails, pockets, UV sphere, tapered cue stick, contact shadow quad), procedural high-res numbered ball textures, and OpenGL ES 3.0 `GLSurfaceView` renderer.
- `app.taiga.games.pool` — 300 Hz deterministic physics engine, 8-Ball / Cutthroat rules, online sync, and Compose + GL HUD screen.
- `app.taiga.games.cricket` — Hand Cricket, Hand gestures, Tournaments.
- `app.taiga.games.ludo` — Ludo engine, live sync, board UI.
- `app.taiga.games.dots` — Dots & Boxes engine & async UI.
- `app.taiga.games.word` — Daily Word puzzle & scoreboard.
- `app.taiga.games.signal` — Signal Room Bayesian lab.
- `app.taiga.games.cloud` — Shared Firestore wrapper with graceful offline fallback.
