# GitMC — Git Version Control for Minecraft Worlds

> **Save snapshots. Create branches. Travel through time.**
> GitMC brings the full Git workflow directly into your singleplayer Minecraft worlds — no external tools required.

---

## What is GitMC?

Every builder knows the feeling: you tear down a structure, try something new, and immediately regret it. Or you want to experiment with a completely different base layout without losing your current progress.

**GitMC solves this.** It gives your Minecraft world a full Git repository — the same technology used by millions of developers to manage code. With a few simple commands you can:

- 📸 **Save snapshots** of your world at any point in time
- 🌿 **Create branches** — build a "survival" and a "creative experiment" version of the same world in parallel
- ⏪ **Switch between branches** and watch your world reload instantly
- 🗂️ **Restore individual region files** from any past commit
- ☁️ **Back up to GitHub** — push your entire world history to the cloud

All of this happens inside Minecraft chat — no terminal, no external apps.

---

## Features

### 🌿 Branching
Create parallel versions of your world. Switch between them with a single command — GitMC auto-saves your current state before switching and reloads the world automatically.

```
/git branch create survival-run
/git switch creative-experiment
/git switch survival-run
```

### 📸 Snapshots (Commits)
Save the current state of your world with a meaningful message.

```
/git save "Built the nether hub"
/git save "Before the big excavation"
```

### 📊 Commit Graph
Visualise your branch history directly in chat — including branch lanes, commit hashes, and labels.

```
/git graph
```
```
* a1b2c3d [survival-run]  Built the nether hub
|
* b2c3d4e  Finished the farm
|
| * c3d4e5f [creative]  Mega castle WIP
| |
| * d4e5f6g  Foundation done
|/
* e5f6789  World created
```

### ⏪ Time Travel
Check out any past commit or branch. GitMC teleports you back to where you were standing before the switch. When you're done exploring the past, `/git latest` takes you straight back to the newest commit — no need to remember which branch you came from.

```
/git log
/git checkout a1b2c3d
/git latest
```

### 🔄 Auto-Commit
Never lose progress again. Configure GitMC to commit automatically on an interval, when you sleep, or when you leave the world.

```
/git autocommit enable
/git autocommit interval 30
/git autocommit sleep on
/git autocommit exit on
```

### ☁️ GitHub Backup
Push your entire world history — including all branches — to a private GitHub repository.

```
/git remote set https://github.com/you/my-world.git
/git token ghp_yourPersonalAccessToken
/git push
/git pull
```

### 🗂️ Region File Restore
Accidentally destroyed a chunk or a whole region? Restore specific `.mca` files from any past commit without touching the rest of your world.

```
/git restore-region a1b2c3d region/r.0.0.mca,region/r.-1.0.mca
```

### 📍 Smart Position Restore
When switching branches, GitMC remembers exactly where you were standing and teleports you back after the world reloads — only if the spot is safe. Configurable: `smart` (default), `spawn`, or `strict`.

```
/git position-mode smart
```

---

## Quick Start

1. Load a singleplayer world
2. Run `/git init` to create a repository for this world
3. Run `/git save "My first snapshot"` to save your first snapshot
4. Build something, then run `/git save "Added the house"` again
5. Run `/git log` or `/git graph` to see your history
6. Create a branch with `/git branch create experiment` and `/git switch experiment`
7. Build something different — then switch back with `/git switch main`

---

## All Commands

| Command | Description |
|---------|-------------|
| `/git` | Show branch + status overview |
| `/git help` | List all commands |
| `/git init` | Initialize a repository for this world |
| `/git fix` | Update `.gitignore` with recommended Minecraft patterns |
| | |
| `/git save <msg>` | Save a snapshot (beginner-friendly alias for commit) |
| `/git commit <msg>` | Save a snapshot |
| `/git status` | Show branch and changed files |
| `/git log [n]` | Show last n commits (default 20) |
| `/git graph [n]` | Show commit graph with branch lanes |
| `/git diff` | Show changed files summary |
| | |
| `/git branch` | List all branches |
| `/git branch create <name>` | Create a new branch |
| `/git branch delete <name>` | Delete a branch |
| `/git branch checkout <name>` | Switch branch (reloads world) |
| `/git switch <branch>` | Switch branch — alias with auto-save |
| `/git checkout <ref>` | Switch to branch or commit hash |
| `/git latest` | Return to the newest commit (exit detached HEAD) |
| | |
| `/git stash` | Stash uncommitted changes |
| `/git stash pop` | Re-apply stashed changes |
| `/git tag` | List tags |
| `/git tag create <name>` | Tag the current commit |
| | |
| `/git remote show` | Show configured remote URL |
| `/git remote set <url>` | Set GitHub remote URL |
| `/git token` | Check if a token is configured |
| `/git token <pat>` | Save your GitHub personal access token |
| `/git push` | Push to remote |
| `/git pull` | Pull from remote |
| | |
| `/git restore-region <hash> <files>` | Restore specific region files from a commit |
| `/git position-mode [smart\|spawn\|strict]` | Set position restore behaviour after branch switch |
| | |
| `/git autocommit status` | Show auto-commit configuration |
| `/git autocommit enable / disable` | Toggle auto-commit |
| `/git autocommit interval <minutes>` | Set commit interval |
| `/git autocommit sleep on/off` | Auto-commit when sleeping in a bed |
| `/git autocommit exit on/off` | Auto-commit when leaving the world |
| `/git autocommit message <template>` | Set message template (`{timestamp}`, `{trigger}`) |

---

## Requirements

| Requirement | Version |
|-------------|---------|
| Minecraft | 26.1 |
| Fabric Loader | ≥ 0.18.5 |
| Fabric API | 0.144.3+26.1 |
| Fabric Language Kotlin | 1.13.10 |
| Java | ≥ 25 |

---

## How It Works

GitMC embeds **JGit** (the Java Git implementation used by Eclipse and many CI tools) directly into the mod — no Git installation needed on your system. Each world gets its own `.git` folder inside the world save directory.

A `.gitignore` is automatically created and maintained, excluding files that change on every session (`session.lock`, `level.dat_old`, `playerdata/`, etc.) so only meaningful world data is tracked.

---

## Privacy & Security

- Your GitHub **Personal Access Token** is stored locally in `config/gitmc.json` — it is never committed to the repository.
- Pushing to GitHub requires a private repository and a PAT with `repo` scope.
- No telemetry, no analytics.

---

## License

MIT — free to use, modify, and redistribute.
