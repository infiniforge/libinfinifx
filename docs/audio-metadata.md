# Audio metadata

Audio analysis is outside this repository. The host or libinfinisound supplies a small immutable snapshot in FxFrameInput.audio. Rendering never performs audio I/O, PCM decoding, beat detection, or callbacks to a player.

## Implemented model and units

AudioFrameMetadata(timestampNanos, rms, peak, bands, lowEnergy, midEnergy, highEnergy, spectralFlux, onsetEvents, bpm, beatPhase):

- timestampNanos: nonnegative monotonic nanoseconds for the analysis snapshot.
- rms, peak, bands, low/mid/high energy, spectralFlux: normalized [0,1] levels. Non-finite values become 0; finite out-of-range values clamp.
- bands: up to 64 normalized bands. Empty means unavailable; no missing bands are invented.
- onsetEvents: up to 32 FxAudioEvent(id, timestampNanos, strength). IDs are stable, monotonically increasing host IDs in snapshot order; strength is [0,1]. An onset is an event, not a sustained boolean. FxEventCursor provides per-runtime deduplication and resets on discontinuity.
- bpm: optional 20–400; other values become unavailable.
- beatPhase: optional cycles normalized to [0,1); finite values wrap.
- channels: optional FxMetadataChannels, max 32 name/value pairs. Keys accept letters, digits, underscore, period, and dash (recommend a reverse-DNS or app prefix). Values clamp to [-1000,1000], non-finite values become zero.

The constructors copy lists/maps they receive and limit their sizes. audio = null is the normal no-audio state. Built-ins remain usable without it.

## Effect consumption and event reuse

CRT/LCD and kaleidoscope do not inspect audio. Water uses lowEnergy/onset only when audioGain is nonzero. Heat-ripple/fire scale source fuel from lowEnergy and accept each new onset ID at most once per runtime. Heat onset fuel injection also requires an event timestamp within 250 ms of presentation time. Fire additionally uses live rms, peak, low/mid/high levels and fresh onset strength to increase its rise rate independently from audioGain. Rotozoom keeps its configured rotation speed and uses beatPhase for a smooth periodic zoom pulse; if phase is unavailable, it uses an attack/release-smoothed low-frequency energy envelope. Reusing the same snapshot does not create repeated bursts. No effect interprets a continuously high onset field as a new event.

## Example snapshot

    val audio = AudioFrameMetadata(
        timestampNanos = analysisTimestampNanos,
        rms = .24f,
        peak = .71f,
        bands = listOf(.08f, .12f, .2f, .4f, .53f, .3f),
        lowEnergy = .38f,
        midEnergy = .27f,
        highEnergy = .11f,
        spectralFlux = .62f,
        onsetEvents = listOf(FxAudioEvent(id = onsetCounter, timestampNanos = onsetTimeNanos, strength = .8f)),
        bpm = 112f,
        beatPhase = .31f,
    )

## Infinimedia adapter

The Infinimedia host adapter uses libinfinisound's existing PCM analysis and does not add a decoder or analyzer. It maps the existing 16 normalized spectrum bands directly, averages indices 0–3 for low, 4–9 for mid, and 10–15 for high energy, computes RMS as the root-mean-square of the existing normalized left/right VU RMS values, and takes peak as the maximum of the existing left/right peak holders. It forwards libinfinisound's BPM estimate and integrates that tempo over playback-position deltas to provide a continuous beat phase for visual modulation. This phase follows the estimated tempo but is not claimed to identify the track's exact musical downbeat. The adapter timestamps each snapshot with monotonic `System.nanoTime()` when the host receives the analyzer update.

A host with its own stable transient event stream can add monotonically increasing IDs and source timestamps as `FxAudioEvent`. Water, heat-ripple, and fire consume event IDs where configured; rotozoom uses beatPhase instead. This library never subscribes to the player or estimates beats from PCM.
