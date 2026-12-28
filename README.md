# Checklists for PineTime

Syncs the markdown checklists in a folder on your Android phone with a PineTime watch. Check an item on either one, and it changes on both.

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
- The app changes only the marks in the checkboxes, and the `reset` line if you change the time in the app.
- Checkboxes in code blocks do not count.
- The app reads the files again when you open it, when the watch syncs, when a list clears, and about every 15 minutes. Android can delay that last one to save power.

The watch holds 40 lists, 100 items per list, 1,400 items in all, and 100 characters per item. The app tells you when something does not fit. The watch cannot show emoji, so it leaves them out. Accented letters lose their accents, and other characters it does not know become a question mark.

## History

When a list clears, the app adds that day to `checklist-history.csv` in the same folder, with one row for each item:

```csv
date,list,item,done,completed_at
2026-03-02,Morning routine,Stretch,TRUE,2026-03-02 08:05:00
2026-03-02,Morning routine,Water the plants,FALSE,
```

- A day runs from one reset to the next, so with a reset at 04:00, a check at 01:00 counts for the day before.
- If the watch was out of reach when the list cleared, its checks correct the rows of that day later.
- If the watch reports a check more than 14 days late, the history stays as it is.
- When you change the clear time, days that already ended keep their rows. If you move the time later, the part of the day between the old and the new time is not recorded.
- Keep the file in UTF-8 if you save it with a spreadsheet program. The app stops and tells you if it is not.
- You can add columns after these five. Do not rename or move the five.

In Google Sheets, import the file and make a pivot table: `item` as rows, `date` as columns, and `COUNTIF` or a filter on `done`.

## Set up the watch

The app shows these steps too, with buttons to copy the values. In Gadgetbridge, open the watch's settings, then **Developer settings**, then **BLE Intent API**:

1. Turn on **Allow GATT interaction through BLE Intent API** and **Broadcast GATT notification Intents through BLE Intent API**.
2. Set the characteristic filter to `00c10001-78fc-48fe-8e23-433b3a1942d0`. Do not leave it empty, because that can make firmware updates fail.
3. Set the package to `net.quinnmchugh.checklists`.
4. Disconnect the watch and connect it again.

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

The firmware's [ChecklistService.md](https://github.com/quinn-p-mchugh/InfiniTime/blob/claude/checklists/doc/ChecklistService.md) describes the protocol.
