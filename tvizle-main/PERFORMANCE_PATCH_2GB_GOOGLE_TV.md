# 2 GB Google TV 1080p stability patch

## Changes
- Keeps 1080p (1088-line ceiling) available on low-memory TVs; does not impose a 720p ceiling.
- The HTML HLS.js profile permits 1080p and disables automatic resolution capping based solely on player size/FPS-drop heuristics.
- Automatic decoder-drop downshift to 720p is disabled so the app does not silently change the user's requested Full HD stream.
- Low-memory buffer limits and lightweight UI rendering remain in place.
- Hardware decoder preference remains enabled; software video decoding is not preferred.

## Important
1080p playback still depends on the TV's hardware codec support, stream codec/bitrate/frame rate, and network throughput. This patch permits 1080p; it cannot make an unsupported codec decode smoothly. Rebuild and install the Android app to apply the Kotlin ExoPlayer change.

## Validation
On the 2 GB Google TV, check source resolution, actual decoded resolution, HW/SW decoder, dropped frames, buffer-ahead, bitrate, and whether the stream is H.264 or HEVC. Test the same stream over stable wired/5 GHz Wi-Fi.
