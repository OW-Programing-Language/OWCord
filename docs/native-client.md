# Native Discord client

`native/Discord.ow` is a complete bot client for programs compiled with the OW
LLVM backend. It needs no JVM at run time. It builds on the
[native runtime](https://github.com/OW-Programing-Language/ow-lang/blob/main/docs/native-runtime.md),
whose task and ownership rules apply here.

```ow
import "@owcord/native/Discord.ow"

fn on_interaction(unused int) -> int:
  set event: discord_event()
  if: json_string(json_get(event, "data"), "name") == "ping"
    call: discord_reply(event, "Pong!", 1)
  return: 0

main:
  call: runtime_start()
  call: ow_rt_on("INTERACTION_CREATE", native_callback("on_interaction"))
  call: discord_start(system_owned_text(ow_sys_getenv("DISCORD_TOKEN")), 1)
  if: not discord_wait_ready(60.0)
    return: 1
  set commands: json_array()
  call: discord_command(commands, "ping", "Check the bot", "")
  call: discord_register_commands("", commands)
  while: not runtime_stopping()
    call: task_sleep(1000.0)
  call: discord_stop()
```

## Events

Register handlers under the Gateway event name before `discord_start`. Each event
runs as its own task. `DISCORD_UP` (payload `READY` or `RESUMED`) and
`DISCORD_DOWN` (payload: close code) report the connection. The cache is updated
before handlers run. `GUILD_CREATE` handlers receive only `id` and `name`; read
the rest from `discord_guild(id)`.

## Connection

The client answers and sends heartbeats, resumes after a drop, identifies again
when the session is invalid, and waits 1 to 60 seconds between failed attempts.
It stops for close codes that cannot be fixed by retrying (4004, 4010–4014) and
puts the code in `discord_fatal`.

## REST

Helpers return a reply. Check it with `discord_ok`, read it with `discord_data`,
describe it with `discord_error`. `discord_call` reaches any other endpoint.

- Requests wait for the limits Discord announces, per route and globally. A 429
  is retried after the delay Discord asks for, up to ten times.
- A 5xx or lost connection is retried three times, except for `POST`, where a
  retry could send a message twice.

## Cache

Guilds, channels, threads, roles and voice states. Members and presences are not
kept; use `discord_fetch_member`. Treat cached values as read-only.

## Not included

Sharding, zlib compression and voice audio. `discord_join_voice` sends the voice
state update that Lavalink or a voice client needs.

## Testing a bot

`native/testing/MockDiscord.ow` runs a REST and Gateway server inside the test
process, records every request and delivers events. `native/client_test.ow` shows
how to use it.
