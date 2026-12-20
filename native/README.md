# OWCord LLVM backend — migration phase 1

This opt-in backend uses OW functions compiled to LLVM, linked to the shared OW system ABI. It does not run Java at execution time. The compiler itself is still Java-hosted.

Implemented here: Discord HTTPS request/response transport, raw Gateway WSS transport adapters, and native SQLite atomic immutable daily reward reservations. The smoke test exercises claim/duplicate/isolation with no Discord credentials.

Not production-ready: the full existing OWCordClient, flOW runtime lifecycle, native JSON event model, Gateway Identify/Heartbeat/Resume/reconnect/sharding, Discord rate limits, interaction dispatch, timezone date validation, full inventory/history, PostgreSQL/MySQL/MariaDB/MongoDB providers, and live Discord tests still need parity work. Existing JVM-based APIs remain unchanged. No automatic fallback or production migration is enabled.

Use a separate native test database. Do not mix JVM and native reward stores for a live campaign. Verify and migrate existing records before switching.

Build as shown in .github/workflows/native-backend.yml. WSS requires a libcurl build advertising that protocol. Native transport handles must be explicitly released. The current native REST adapter accepts a trusted relative endpoint, not arbitrary user-provided URLs. No tokens are stored in the repository.

## Phase 2 (experimental)

NativeGateway.ow builds Identify/Resume/Heartbeat payloads and processes ACK, sequence, reconnect and invalid-session events. NativeInteractions.ow provides guild command registration and ephemeral callbacks. CompatibleRewards.ow implements the existing JVM SQLite record format, including atomic duplicate protection and JSON payloads; the smoke fixture reads a JVM-format record and inserts a native record. This is not a complete session supervisor, rate-limit implementation or full SDK parity. Use a copy of the database for testing; keep JVM production deployment unchanged.

## Complete client

Discord.ow supersedes the phase 1 and 2 adapters for new bots: supervised Gateway, REST rate limits, cache, interactions and builders. See [docs/native-client.md](../docs/native-client.md).

DiscordVoice.ow is optional and plays audio in voice channels. See [docs/native-voice.md](../docs/native-voice.md).
