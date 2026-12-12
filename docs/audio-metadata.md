# Audio metadata

Audio analysis is outside this repository. The host or libinfinisound supplies a small immutable snapshot in FxFrameInput.audio. Rendering never performs audio I/O, PCM decoding, beat detection, or callbacks to a player.

## Implemented model and units

AudioFrameMetadata(timestampNanos, rms, peak, bands, lowEnergy, midEnergy, highEnergy, spectralFlux, onsetEvents, bpm, beatPhase):

- timestampNanos: nonnegative monotonic nanoseconds for the analysis snapshot.
- rms, peak, bands, low/mid/high energy, spectralFlux: normalized [0,1] levels. Non-finite values become 0; finite out-of-range values clamp.
- bands: up to 64 normalized bands. Empty means unavailable; no missing bands are invented.
- onsetEvents: up to 32 FxAudioEvent(id, timestampNanos, strength, onset). The optional onset details retain the media presentation time in microseconds, coverage, steepness, band distribution, and confidence. IDs and presentation timestamps increase in snapshot order; strength is [0,1]. An onset is an event, not a sustained boolean. FxEventCursor provides per-runtime deduplication and resets on discontinuity.
- bpm: optional 20–400; other values become unavailable.
- beatPhase: optional cycles normalized to [0,1); finite values wrap.
- channels: optional FxMetadataChannels, max 32 name/value pairs. Keys accept letters, digits, underscore, period, and dash (recommend a reverse-DNS or app prefix). Values clamp to [-1000,1000], non-finite values become zero.

The constructors copy lists/maps they receive and limit their sizes. audio = null is the normal no-audio state. Built-ins remain usable without it.

## Effect consumption and event reuse

CRT/LCD and kaleidoscope do not inspect audio. Water uses lowEnergy/onset only when audioGain is nonzero. Heat-ripple/fire scale source fuel from lowEnergy and accept each new onset ID at most once per runtime. Heat onset fuel injection also requires an event timestamp within 250 ms of presentation time. Fire additionally uses live rms, peak, low/mid/high levels and fresh onset strength to increase its rise rate independently from audioGain. Rotozoom keeps its configured rotation speed and uses beatPhase for a smooth periodic zoom pulse; if phase is unavailable, it uses an attack/release-smoothed low-frequency energy envelope. Reusing the same snapshot does not create repeated bursts. No effect interprets a continuously high onset field as a new event. Beat lightning filters the host's onsets using per-node sensitivity and cooldown. `FxFrameInput.onsetEpoch` clears its trigger history on a host timeline discontinuity. An optional `FxTriggerObserver` reports a node's decision and frame time for each evaluated onset. It runs on the render thread and must return promptly. BPM and phase remain available for continuous modulation.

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

InfiniMedia maps Sound's 16 display bands and VU measurements to continuous
audio levels. It integrates Sound's tempo estimate over playback-position
deltas for phase modulation. A separate PCM onset detector reports musical
attacks in media time. Media translates those attacks into the presentation
clock before supplying `FxAudioEvent` snapshots to the renderer.
