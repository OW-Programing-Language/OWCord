# Native voice

`native/DiscordVoice.ow` plays audio in voice channels. It is optional: only
programs that import it need libsodium.

```ow
import "@owcord/native/DiscordVoice.ow"

fn on_state(unused int) -> int:
  return: voice_state_event(discord_event())

fn on_server(unused int) -> int:
  return: voice_server_event(discord_event())

# Before discord_start (intents must include GUILD_VOICE_STATES, 128):
#   call: voice_start()
#   call: ow_rt_on("VOICE_STATE_UPDATE", native_callback("on_state"))
#   call: ow_rt_on("VOICE_SERVER_UPDATE", native_callback("on_server"))

fn play(guild string, channel string, ogg ptr) -> int:
  set problem: voice_join(guild, channel, 0, 0, 30.0)
  if: problem != ""
    return: log_line("ERROR", problem)
  call: voice_speaking(guild, 1)
  call: voice_feed(guild, ogg)
  while: voice_connected(guild) and not voice_idle(guild)
    call: task_sleep(20.0)
  call: voice_speaking(guild, 0)
  return: voice_leave(guild)
```

Also link the runtime's voice part:

```sh
clang ... native-system/ow_runtime_voice.c $(pkg-config --cflags --libs libsodium)
```

- Audio is Opus with 20 ms packets, as Ogg (`voice_feed`) or packet by packet
  (`voice_send`). `voice_queued` tells how much waits; keep it to a few seconds.
- One connection per server. `voice_status` is `new`, `connecting`, `ready` or
  `dead`; `voice_connected` is true for all but `dead`.
- When a voice server restarts (4015), the connection breaks or the call moves,
  the module reconnects by itself and queued audio continues afterwards. After
  a kick, or an error that reconnecting cannot fix, the status is `dead`.
- `voice_release` closes the connection but stays in the channel, for programs
  that let a Lavalink server speak.
- End-to-end encryption (DAVE) is used when Discord asks for it. The bot joins
  by invitation and asks for a new one when the group changes. It trusts the
  voice gateway and does not verify the other members.
- Sending only; received audio is ignored.

`native/voice_test.ow` runs all of this against `testing/MockVoice.ow`.
