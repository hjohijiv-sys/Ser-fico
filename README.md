# Seráfico

Simple Android `.log` file viewer.

<!-- CI trigger: verify the experiments branch build workflow. -->

## How it works

- Tap **+** and enter a display name for the log source.
- Attach an existing `.log` file through Android's document picker.
- Select the content format: Plain text, ANSI, HTML, Markdown or JSON.
- The selected format is shown on the card and used to render the log content.
- The card refreshes automatically every 2 seconds. Use **Remove** to remove a configured source.

### Format support

- **Plain text:** displays the file without formatting.
- **ANSI:** interprets ANSI SGR colors and text styles.
- **HTML:** renders Android-supported HTML markup as styled text. It is not a full browser or complete CSS engine.
- **Markdown:** renders common headings, bold, italic, inline code, lists and quote lines.
- **JSON:** pretty-prints valid JSON objects and arrays; invalid JSON remains unchanged.

The app does not create, execute, stop or modify scripts. It only reads the selected files through Android's Storage Access Framework and the persistent read permission granted by Android.

## Development

Native Android project using Java and XML layouts.