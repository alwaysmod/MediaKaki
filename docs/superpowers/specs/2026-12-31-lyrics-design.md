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

**Not doing:** Spotify's own lyrics, timing nudge buttons, translation.
No code from SimpMusic (GPL); only the same public services.

**Word-by-word timing** (added 2027-01-01, approved in conversation): the highlight followed a
steady sweep, so it fell behind or ran ahead of the singer.
- KuGou is asked first, for its word-timed (KRC) copy. Its title and credit lines are dropped.
- KuGou is searched by title and artist, then by title alone: uploads named after both can crowd
  the real recording out. A copy still has to match on title, artist and length.
- KuGou often runs about a second late (High and Dry 0.9 s, Karma Police 1.3 s, measured against
  the audio). Its copy is moved by the median gap to LRCLIB's matching line starts, when at least
  four match and half of them are within 0.5 s of that median.
- Without word times: LRCLIB before KuGou's line copy (except Chinese titles), and the sweep
  lasts as long as the line's letters take at the song's typical pace, never past the next line.
- Lyrics kept by 1.14 and before are dropped, to be fetched again with word times.

**Approaches:** per-source switches (rejected: the user cannot know which source has a song);
fixed automatic order (chosen).
