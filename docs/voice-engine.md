# Voice engine: host-side recognition with spoken names

VoiceSorcery no longer loads a speech model on clients. The client captures a
short utterance, sends it to the Minecraft server, and the server calls a local
whisper.cpp-compatible HTTP service. Clients contain no model, no `whisper-jni`,
no voice profiles, and no similarity thresholds.

## Flow

1. While the player holds the wand gesture, the client captures microphone
   audio locally with the energy VAD and sends the bounded 16 kHz mono PCM16
   utterance once speech ends.
2. The Minecraft server matches that player's **spoken names** against their
   currently castable pages (active attuned pages plus the enrolled cantrip).
3. The server sends a WAV and a prompt containing those spoken names to
   `POST {voice.recognition.endpoint}/inference` as multipart form-data with
   `response_format=json`, `temperature=0.0`, and `temperature_inc=0.0`.
4. The returned transcript is normalized (lowercase, punctuation to spaces) and
   compared **exactly** with the active spoken names. No fuzzy match is used.
5. One exact match returns that page id to the requesting client. The client
   sends `CastBegin` with the voice source only if the player is still holding
   the gesture. Otherwise the attempt is discarded.

A page's display name is independent free text. Its spoken name is a separate
server-validated field: one to three ordinary English words from the bundled
dictionary (a broad English word list: google-10000-english plus
dwyl/english-words `words_alpha`, Unlicense), plus the game's own vocabulary.
Spoken names are unique per player.
They are stored in server-side player progress and synced owner-only to the
client. Older pages simply have no spoken name until one is assigned.

## Server configuration

`config/voicesorcery/server.json`:

```json
{
  "voice": {
    "recognition": {
      "enabled": true,
      "endpoint": "http://127.0.0.1:9934",
      "requestTimeoutMs": 6000,
      "maxConcurrentRequests": 10,
      "maxQueuedRequests": 10,
      "maxAudioMs": 4000,
      "healthIntervalMs": 3000
    }
  }
}
```

- `endpoint` is contacted only by the Minecraft server. Bind the speech service
  to loopback; the mod checks `GET /health` and advertises voice availability to
  clients. When unavailable, players stay in keyboard mode.
- `maxConcurrentRequests` lets a burst of players reach a batching speech
  service at the same time. A stock whisper.cpp server serializes inference
  internally; use a batching front end for crowds, or lower this to `1` if only
  the stock server is running.
- `latencyCompensationEnabled` (default `true`), `latencyCompensationRatio`
  (default `1.0`), and `minVoiceChannelTicks` (default `2`) make **voice-only**
  channel time respond to the server-measured recognition delay. One tick is
  subtracted per 50 ms of measured latency times the ratio, applied after the
  normal voice multiplier, never below the floor. Keyboard channel time is
  never changed. The latest matched voice sample is used once and expires after
  five seconds.
- Audio is bounded in size, validated, never written to disk, and not logged.
  Only operational availability and latency are logged.

## Host speech service

The service owns the model and GPU backend. It must implement:

- `GET /health` — any 2xx response means ready.
- `POST /inference` — multipart form-data with `file` (WAV), `prompt`, and
  optional whisper.cpp fields; returns `{"text": "..."}`.

The mod was tested on Linux with an AMD RX 9060 XT using ROCm 7.2 and a
PyTorch/Transformers batch server running Whisper large-v3-turbo in fp16. That
service uses dynamic batching (40 ms window, up to ten clips) and returns all
ten simultaneous requests in about 0.8 seconds. The ROCm fast-attention path
must be enabled (`TORCH_ROCM_AOTRITON_ENABLE_EXPERIMENTAL=1` in the tested
stack), and every batch size must be warmed before `/health` reports ready,
because ROCm compiles attention kernels per batch shape.

A stock whisper.cpp server can serve the same API for single-player or small
groups, but it holds a global inference lock, so requests queue.
