# Synced lyrics in the widget

Approved in conversation on 2026-12-31 (mock-up: layout A).

**Why:** follow the words on the Screenmate for Spotify, YouTube Music and RadioKaki.

**Goals**
- A lyrics button beside locate and close, always enabled. Off by default; the choice is kept.
- On, with lyrics found: title and artist move (animated) to the top row and scroll if long; the
  current line and the next one, close together.
- No lyrics: title and artist stay where they are. No message.
- Nothing is sent while lyrics are off. Found lyrics are kept on the device.
- Every lyrics request asks for HTTP compression.
- The app's main screen says which source the current song's lyrics came from.

**Sources** (no switches): LRCLIB, then KuGou and NetEase; Chinese titles ask KuGou and NetEase
first. A copy counts only with the same title and artist, a length within 3 s, and line timing.

**Not doing:** Spotify's own lyrics, word-by-word timing, timing nudge buttons, translation.
No code from SimpMusic (GPL); only the same public services.

**Approaches:** per-source switches (rejected: the user cannot know which source has a song);
fixed automatic order (chosen).
