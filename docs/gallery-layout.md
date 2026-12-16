# Gallery layout and commit search

0.5.0 follows the official gallery's navigation and page structure: a header with Gallery, Docs and Source; fourteen ordered projection types on the left; the unchanged upstream interactive viewer in the middle; and a right rail explaining the projection, its input and its usefulness, with a link to the official example. When a category has multiple local extractors the center exposes a variant selector. Categories that do not apply still have their explanation and example. Repository map is example-only; the local Files view remains removed.

Before and After show the previous and latest commits by default. Their popups filter the latest 2,000 commits on the current branch by full or abbreviated hash and full commit message. The opposite selected commit is excluded from the picker. The compare button and execution path reject equal commit IDs as a second check. Working-tree comparisons remain available in After.

The new original SVG icon uses two offset glass planes and a mint change mark. The separate tool-window icon has light and dark forms.

Verified in the IDEA 2026.3.1 sandbox: all 14 categories, Java default, explanation rail, real chooser search by commit message and hash, exclusion of the opposite commit, and Enter selection. The distribution passed the plugin structure and CLI smoke tests.
