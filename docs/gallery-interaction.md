# Gallery-style interaction

0.4.0 uses the upstream interactive Projections viewer for the graph itself. The IDEA host adds only a left list of applicable projection types and a compact Before / After commit bar. The official viewer owns Diff, Side by side, Animated, Swipe, Changes / All, filters and graph settings. The host does not duplicate those controls.

Clicking a static projection switches immediately without resetting the revision range. Static views update after a short pause when the revision selectors change. Recent committed projections can reuse one of four local previews; working-tree and trusted project-code runs are never cached. Refresh clears the committed-preview cache.

Verification: the IDEA sandbox switched Java → Maven → Java using the visible left list and reused the first preview while keeping the same revision pickers. A separate test in Chromium operated the shipped viewer's Side by side, Animated, Swipe, Diff, All and Changes controls and checked their selected states. It also verified the animation playback control appears. This is not a claim of pixel parity with the gallery, nor an end-to-end verification of embedded full-screen.
