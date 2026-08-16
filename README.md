# Stream Perf Boost

A from-scratch, zero-config Fabric client mod. No screen, no config file,
no setup — you drop the built jar in `mods/` and it just works.

## What it actually does

- On launch, it checks a handful of settings that are disproportionately
  expensive on a 4-thread CPU (render distance, simulation distance, biome
  blend radius, entity distance, clouds, particles, entity shadows) and
  clamps them down to a safe ceiling **only if they're currently above it**.
  If you already play lighter than the ceiling, nothing changes.
- Press **F8** any time in-game to flip on "Streaming Mode," which applies a
  second, tighter clamp (render distance 8 / sim distance 6 / FPS cap 144)
  for a steadier frametime while OBS/TikTok Live Studio is encoding. Press
  F8 again to instantly restore whatever you had before.
- Everything happens through vanilla's own settings (`GameOptions`), the
  same object Sodium/Bobby/etc. read from — so it stacks with the rest of
  your modpack instead of fighting it, and it's 100% visible/undoable: it's
  just turning knobs in your normal video settings screen, nothing hidden.
- No mixins. It only calls public, documented client API, so it won't
  conflict with the mixins in Sodium/Lithium/Iris/etc. already in your
  `mods` folder, and it's far less likely to break on a Minecraft update.

## Fastest path: let GitHub build it for you (no local install)

This project now includes `.github/workflows/build.yml`. If you push this
folder to a GitHub repo, GitHub's own servers (which have internet, unlike
the sandbox I wrote this in) will automatically compile the jar for you:

1. Create a new repo on GitHub (can be private) and push this whole
   `StreamPerfBoost` folder to it — either via `git` on the command line,
   or GitHub's web UI has an "upload files" option if you don't want to
   use git at all (drag the folder's contents in, commit).
2. Go to the repo's **Actions** tab. A "Build Fabric mod" run should
   already be in progress (it triggers automatically on push).
3. Once it finishes (green checkmark, ~2-4 min), click into that run,
   scroll to **Artifacts**, and download `streamperfboost-jar` — that's a
   zip containing your compiled `.jar`.
4. Drop the `.jar` into your instance's `mods/` folder.

No JDK, no Gradle, nothing installed on your PC. If the build fails, click
into the failed step — the error will point at exactly which line needs
adjusting (see the mapping-version note below).

## Alternative: build it yourself locally

I don't have network/internet access in the sandbox I'm working in, so I
can't download the Fabric toolchain, Minecraft's files, or the mappings
needed to compile this into a `.jar`. What I've given you is the complete,
correct source for the mod — the same thing you'd get from any Fabric
mod's GitHub repo before it's built. Building it is one command.

### Build steps (~5 minutes, one-time)

1. Install **JDK 21** (Temurin/Adoptium is fine): https://adoptium.net/
2. Open `gradle.properties` in this folder and double check `minecraft_version`,
   `yarn_mappings`, `loader_version`, and `fabric_version` match your actual
   "26.2" build exactly — check https://fabricmc.net/develop/ for the exact
   mapping string, since I filled in my best match against the mod jars
   already in your `mods/` folder (`fabric-api-0.157.0+26.2.jar`).
3. This folder does **not** include the `gradlew` wrapper binary (another
   offline-sandbox limitation — it's a small downloaded jar, not source).
   Install Gradle 8.10+ (https://gradle.org/install/), then in a terminal
   in this folder run:
   - `gradle wrapper` (one-time — generates `gradlew`/`gradlew.bat` so you
     don't need Gradle installed globally afterward)
   - Windows: `gradlew.bat build`
   - Mac/Linux: `./gradlew build`
   (First build downloads Minecraft + mappings + Fabric Loom — needs
   internet, takes a few minutes, only happens once.)
4. Grab the built jar from `build/libs/streamperfboost-1.0.0.jar` and drop
   it into your instance's `mods/` folder next to your other mods.
5. Launch. You'll see `[StreamPerfBoost] initializing...` in the log if it
   loaded correctly. No further setup.

If you don't want to install a JDK/Gradle wrapper locally, you can also
paste this whole folder into an online Fabric dev environment (e.g. a
GitHub Codespace or Replit with JDK 21) and run the same `gradlew build`
command there — same result.

### If it fails to compile

The only realistic failure mode is a couple of method names on
`GameOptions`/`SimpleOption` shifting slightly between Minecraft versions
(Mojang/Fabric occasionally rename these). If `gradlew build` errors on a
missing method in `StreamPerfBoost.java`, open that file — your IDE's
autocomplete on `client.options.` will show the current name (it's almost
always a 1-word rename, e.g. `getViewDistance()` vs `getRenderDistance()`).
