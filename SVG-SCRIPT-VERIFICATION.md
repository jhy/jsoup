# Self-closing SVG script parsing

Task `a2d1782b-48d0-46dd-958a-305c238f66d8`, specification revision 8.

## Reproduction and cause

A baseline probe compiled the pre-fix foreign-content handler in isolation and parsed `<svg>` with a script followed by `<circle/>`, then a paragraph outside the SVG. The probe varied only the script tag. Both `<script/>` and `<script />` lost the circle and paragraph. The paired `<script></script>` preserved both.

`HtmlTreeBuilder.insertForeignElementFor` immediately pops a self-closing foreign element. The foreign-content handler in `src/main/java/org/jsoup/parser/HtmlTreeBuilderState.java` still switched the tokenizer to `ScriptData` after popping a self-closing SVG script, so the tokenizer consumed subsequent markup while looking for a script end tag. The existing worktree fix skips that transition for self-closing SVG scripts.

## Acceptance evidence

- **Self-closing SVG scripts parse correctly.** `HtmlParserTest.selfClosingSvgScriptPreservesFollowingMarkup` checks both forms for an empty script in the SVG namespace.
- **Following markup is preserved.** The same test checks the next SVG child and the paragraph immediately following the SVG, including its text.
- **HTML script parsing is preserved.** The fix is scoped to SVG foreign content. The existing `HtmlTreeBuilderTest.scriptInBodyUsesScriptData` exercises the HTML path. The existing `svgScriptParsedAsScriptData` and `allowCustomDataInForeignElements` tests cover adjacent foreign-content behavior.
- **The change is scoped to the report.** The existing code diff affects the foreign-content handler and its regression test. The existing worktree files were preserved during this review.
- **Test results.** The checkout's prior Maven reports show 355 passing `HtmlParserTest` cases, 39 passing `HtmlTreeBuilderTest` cases, and 104 passing `ParserSoakIT` cases. The current full-suite outcome is in the separate DevOS result for the approved `mvn verify` command. The command uses Maven's default profile, which excludes tests tagged `long-running`.

The approved target requests a browser recording and contains only the Maven command. It supplies no browser scenario or walkthrough, so the recording is blocked by the approved definition.
