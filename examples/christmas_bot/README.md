# Christmas Calendar Bot

OWCord-powered December 1–24 Advent event. The bot uses OW for Discord interactions,
the existing DailyRewards storage facade for the inventory, and a small JVM
extension for validated YAML and secure random reward draws.

## Commands

- `/christmas calendar`: private 24-door interactive calendar.
- `/christmas inventory`: private list of collected rewards.
- The calendar also contains an Inventory button.
- Today is blue; collected days are green; all other days are gray with a lock.
  Clicking an unavailable door is rejected server-side. Reopen the calendar to
  refresh its state after claiming.
- Discord requires a subcommand when a command has subcommands, so bare
  `/christmas` is not invokable.

Every guild/user/campaign/date can have exactly one saved reward. Multiple
clicks and concurrent requests return the original immutable reward. Clicking
an old door cannot claim today's reward. Missed days cannot be recovered.
The virtual inventory persists after restart and remains viewable after
December 24. Coins/crates are inventory labels only, not real balances or
external Minecraft rewards.

## Configuration and launch

From the repository root, edit `examples/christmas_bot/rewards.yml`.
Each pool must total 100 using positive integer percentages. Optional per-day
pools replace the default. Change the year to start a new event; keep the
timezone unchanged during a running event. Reward names are at most 60
characters. Configuration is read at startup; restart to apply changes.

Build the OW compiler and OWCord JVM bridge and install flOW as documented
in the root README. Set these environment variables:

```text
DISCORD_BOT_TOKEN=...
DISCORD_APPLICATION_ID=...
DISCORD_GUILD_ID=...
OWCORD_GATEWAY_INTENTS=1
OWCORD_STORAGE=sqlite
OWCORD_STORAGE_SQLITE_PATH=.owcord-data/christmas.db
OWCORD_CHRISTMAS_CONFIG=examples/christmas_bot/rewards.yml
```

Use a persistent data volume and back up your database. Never commit tokens.
Other supported DailyRewards backends also work (see docs/DAILY-REWARDS.md).

```sh
java -cp "../ow-lang/target/OwIDE.jar:runtime-bridge/target/owcord-runtime-0.1.0-SNAPSHOT.jar" dev.oreo.Main run examples/christmas_bot/main.ow
```

On Windows use a semicolon in the classpath. Invite a dedicated bot to a test
guild with bot and applications.commands scopes. Do not configure an HTTP
interactions endpoint for this Gateway bot.

## Verification

Run the Java bridge tests and OW type-check in CI. For a live test during the
campaign, invoke calendar, click today's door, click it again, click a locked
door, inspect inventory, restart, and verify that the same reward persists.
Try another Discord account to verify isolation. Live human clicks have not
been verified by this code change.
