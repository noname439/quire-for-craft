# Quire

A personal, unofficial Android client for [Craft](https://www.craft.do) docs, built for full offline use.
It talks to Craft only through Craft's public API (an API connection created in Craft's Imagine tab).

## What it does

- Downloads the whole space (folders, documents, sub-pages, images) and keeps it on the phone.
- Searches every downloaded document offline, including Chinese text.
- Edits text offline: Title/Subtitle/Heading/Strong/Body/Caption, bullet, numbered and to-do lists,
  indent (→) and outdent (←), focus (quote) and block (callout) decorations, bold, italic,
  strikethrough, highlight, code, sub-pages, and photos (library or camera).
- Sends edits to Craft a few seconds after typing stops. With *Sync automatically* on (Settings, default),
  it also syncs when the app opens, every 2 minutes while it is open, and every 15 minutes in the background.
- Editing hides markdown markers (`**`, `~~`, `==`, links) and shows the formatting, as Craft does.
- The **+** on the keyboard bar (or *Add block below…* on a long press) adds a text, heading, to-do, list,
  focus, block, sub-page or image line right under the current one.
- Two-pane layout on an unfolded Fold or tablet.

Tables, collections and whiteboards are shown read-only (tables) or as placeholders.

## Safety rules (enforced in `sync/SyncEngine.kt`)

1. **No document deletes.** The app has no code that deletes a document in Craft. Block deletes are
   only sent for blocks the user deleted in the app, and deleting a sub-page or image asks first.
2. **Changes only.** Each edit is sent block by block. A whole document is never re-uploaded.
3. **Backup before writing.** Before sending edits to a document, Craft's current version is
   downloaded and saved on the phone (Settings → Backups). Any backup can be copied as text or
   restored as a *new* document. When sync brings a newer version from Craft, the phone's previous copy is
   saved too.
4. **Conflict stop.** If the document changed in Craft since the phone last downloaded it, nothing is
   sent. Both versions are saved, and the document shows "Keep my edits" / "Use Craft's version".
5. Rejected edits stop that document's sync and are kept until the user retries or discards them.

Craft's own version history is an additional safety net.

## Build

GitHub Actions builds a signed APK on every push to `main` and publishes it as a release
(`quire-N`). The build log summary is pushed to the `ci-status` branch.
