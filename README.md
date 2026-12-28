# Checklists for PineTime

Syncs the markdown checklists in a folder on your Android phone with a PineTime watch. Check an item on either one, and it changes on both. You can make and edit the lists in the app, or in any other app that opens text files.

It needs:
- the [InfiniTime firmware with the Checklists app](https://github.com/quinn-p-mchugh/InfiniTime/tree/claude/checklists) on the watch
- [Gadgetbridge](https://gadgetbridge.org) on the phone, which carries the messages between the two
- Android 8 or newer

The app has no internet access.

## Your files

Each `.md` file in the folder that has checkboxes becomes a list. The file name is the list's name.

```markdown
---
reset: "04:00"
---
- [ ] Stretch
- [x] Water the plants
```

- `reset` clears the list every day at that time. Leave it out, and the list never clears.
- `reset_days: [mon, tue, wed, thu, fri]` below it clears the list only on those days. On the other days, checks stay.
- Headings and nested items show up in the app as in the file. The watch shows all items one below the other.
- As long as you do not edit a list in the app, the app changes only the marks in the checkboxes, and adds item IDs (see below).
- Each item in a list that clears every day gets a short ID at the end of its line, like `- [ ] Stretch ^0k3f9a2`. With it, an item keeps its history when you rename or move it, here or in another app. The app and the watch hide the ID. It has the form of an [Obsidian block identifier](https://obsidian.md/help/links), so Obsidian hides it in reading view too. If you delete an ID, the app makes a new one.
- The app waits until a file has not changed for a minute before it adds IDs, so that it does not interrupt you in another app.
- Checkboxes in code blocks do not count.
- The app reads the files again when you open it, when the watch syncs, when a list clears, and about every 15 minutes. Android can delay that last one to save power.

The watch holds 40 lists, 100 items per list, 1,400 items in all, and 100 characters per item. The app tells you when something does not fit. The watch cannot show emoji, so it leaves them out. Accented letters lose their accents, and other characters it does not know become a question mark.

## Make and edit lists

- **New list** asks for a name and makes a file with that name. Press Enter after each item to go on with the next one. Paste several lines to make several items.
- The pencil in an open list edits all items: rename, move, or delete them. An item moves with everything nested below it. To put it under another heading, drag it there, or tap its handle and choose **Move to section…**. **Undo** brings a deleted item back. Going back saves, like **Done**. To leave without saving, choose **Discard changes** in the menu. In a list with headings, the **+** next to a heading adds an item there. **Add item** at the bottom of an open list adds one without the editor.
- In a list with headings, items from **Add item** go to **Uncategorized**, which is the part of the file above the first heading. If the file starts with a title, a single `#` heading, it is the part below the title.
- The menu of a list has **Uncheck all**, **Hide checked items**, **History**, **List settings**, **Rename**, **Edit as text**, and **Delete list**. The app asks before it deletes a list, because that cannot be undone.
- **Hide checked items** is a choice for each list, on the phone and in widgets. The watch still shows all items.
- **Edit as text** shows the whole file. Use it to add headings, notes, and nested items. Tap the text to see the toolbar. It has checkbox, heading, outdent, indent, move line up, move line down, bold, and italic. Undo and redo are at the top. Hold an icon to see its name. A filled icon means that the text at the cursor already has it. A second tap on checkbox, heading, bold, or italic removes it again. Enter after an item starts the next one, and Enter on an empty item ends the list.
- Lists show `**bold**` and `*italic*` text as bold and italic. The watch and widgets show it as plain text.
- If another app changes a file while you edit it, the app asks which version to keep.
- The lines at the top right of the overview open the **List order**: A to Z, or your own order. The watch uses the same order.
- In **List settings** you can choose when the list clears.
- There you can also take a list off the watch, or choose it to open with a swipe to the left on the watch face. Only one list can have the swipe.

## Widget

Hold an empty place on your home screen, choose **Widgets**, then **Checklists**, and pick a list. Tap an item to check it, or the title to open the list in the app. Each widget shows one list, and you can add several. To show another list, hold the widget and open its settings. Android 11 and older cannot do that, so remove the widget there and add it again.

## History

**History** in the menu of a list shows how often each item was done in the last 7 and 30 days.


When a list clears, the app adds that day to `checklist-history.csv` in the same folder, with one row for each item:

```csv
date,list,item,done,completed_at,item_id
2026-03-02,Morning routine,Stretch,TRUE,2026-03-02 08:05:00,0k3f9a2
2026-03-02,Morning routine,Water the plants,FALSE,,1b7xq04
```

- A day runs from one reset to the next, so with a reset at 04:00, a check at 01:00 counts for the day before. If a list does not clear on the weekend, Friday lasts until Monday.
- If the watch was out of reach when the list cleared, its checks correct the rows of that day later.
- If the watch reports a check more than 14 days late, the history stays as it is.
- When you change the clear time, days that already ended keep their rows. If you move the time later, the part of the day between the old and the new time is not recorded.
- Keep the file in UTF-8 if you save it with a spreadsheet program. The app stops and tells you if it is not.
- `item_id` stays the same when you rename an item. Older rows of a renamed item or list get the new name.
- Deleting a list or an item keeps its rows.
- You can add columns of your own. Do not rename or move the ones above.

In Google Sheets, import the file and make a pivot table: `item` as rows, `date` as columns, and `COUNTIF` or a filter on `done`.

## Set up the watch

The app shows these steps too, with buttons to copy the values. In Gadgetbridge, open the watch's settings, then **Developer settings**, then **BLE Intent API**:

1. Turn on **Allow GATT interaction through BLE Intent API** and **Broadcast GATT notification Intents through BLE Intent API**.
2. Set the characteristic filter to `00c10001-78fc-48fe-8e23-433b3a1942d0`. Do not leave it empty, because that can make firmware updates fail.
3. Set the package to `net.quinnmchugh.checklists`.
4. Disconnect the watch and connect it again.

If the watch keeps saying "Not synced", Android may still remember the watch from before the firmware update, without the part that carries the lists. Disconnect it in Gadgetbridge, choose **Forget** in Android's Bluetooth settings, turn Bluetooth off and on, and connect again in Gadgetbridge. Do not delete the watch in Gadgetbridge, because that also deletes the settings above.

## Security

Pair the watch with the code it shows. From then on, the watch exchanges checklists only over connections that are encrypted with a key from such a pairing. Until a phone has paired, any Bluetooth device nearby can read and replace the lists on the watch.

Gadgetbridge does not prove to the app that a message comes from it. The app only listens to the Bluetooth address of your watch, and asks before it switches to another one. An app on the phone that knows that address could still imitate the watch and check or uncheck items, also in the history of the last 14 days. It could not read your lists or change anything else.

## Build

You need JDK 21 and the Android SDK.

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug   # tests and lint
./gradlew :app:assembleRelease                    # app/build/outputs/apk/release/
```

Some tests run the watch's real code. Build it in the firmware repository first, or they are skipped:

```bash
tests/checklist/run.sh /tmp/watch                             # in the InfiniTime repository
WATCH_PROGRAM=/tmp/watch ./gradlew :app:testDebugUnitTest     # here
```

Set `SCREENSHOTS` to a folder to save pictures of the screens during the tests.

To sign releases, put the key and a `keystore.properties` file with `storeFile`, `alias`, and `password` in this folder. Git ignores both. **Keep a backup of them.** Android only installs an update that is signed with the same key.

## Code

| Package | Contents |
|---|---|
| `core` | Reading and changing files, resets, history, merging, and the watch protocol. Plain Kotlin without Android. |
| `data` | The folder, the settings, and the app's saved state |
| `sync` | Gadgetbridge, background work, and the link between them and `core` |
| `ui` | The screens |
| `widget` | The home screen widget, made with [Jetpack Glance](https://developer.android.com/develop/ui/compose/glance) |

The firmware's [ChecklistService.md](https://github.com/quinn-p-mchugh/InfiniTime/blob/claude/checklists/doc/ChecklistService.md) describes the protocol.
