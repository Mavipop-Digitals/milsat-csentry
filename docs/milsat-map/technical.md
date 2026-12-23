# milsat.json and how a form picks up the Milsat map

A short technical reference for people who build or deploy forms for CSEntry Milsat.

## The short version: from a form to the phone

You make a form on a computer, bundle it with one small settings file, and put it on the phone. The phone then runs the form, and the Milsat map takes care of the map part.

```
1. Design the form        CSPro on Windows          you get the .ent (the form's source)
        |
2. Compile it             CSEntry on Windows        you get the .pen (the form the phone can run)
        |
3. Add two small files    by hand                   the .pff (how to start it) and milsat.json (what to draw)
        |
4. Put the folder on the phone                      folder copy, file link, or your web server (see below)
        |
5. Open it on the phone   CSEntry Milsat            the app list shows it, tap it, then tap +
        |
6. The Milsat map opens   automatically             the user picks a frame, draws, saves,
                                                    and the form starts with the shape already filled in
```

Three files travel together, always in one folder:

- **`.pen`** is the form. Without it there is nothing to run.
- **`.pff`** says "start this form and keep the data here". It is how CSEntry finds the form.
- **`milsat.json`** says "when someone adds a record, let them draw a point, a line or a polygon". CSEntry itself ignores this file; only the Milsat map reads it, and only because it sits next to the `.pen`.

If you use a web server (CSWeb) to hand out forms, the phone downloads the same folder from the server instead of you copying it. What the server hands out is a single zip, built by the CSPro Deploy tool from a deployment file (`.csds`). That file has a list of files, and **only the files on that list go into the zip**. So list three things: the form (`.ent`, which Deploy turns into the `.pen` for you), the `.pff`, and `milsat.json`. All three in the same folder.

On the phone, CSEntry unzips the package into its own folder named after the package, and `milsat.json` lands beside the `.pen`, which is exactly where the map looks for it. On later updates the phone only replaces files that changed, so an edited `milsat.json` comes down too, as long as it is on the list and "only on first install" is not ticked for it.

If `milsat.json` is left off the list, the form still opens but the map falls back to drawing a single point.

This comes from reading the CSPro Deploy and sync source in this repo. It has not been run end to end through a real CSWeb server yet; the copy and file-link routes below have been tested on a device.

## The package

A Milsat form is a folder with three files that sit side by side:

```
MilsatPolygon/
  MILSAT_POLYGON.pen     compiled form: dictionary, screens, logic
  MILSAT_POLYGON.pff     run settings: which application, where the data goes
  milsat.json            what the Milsat map step asks of the user
```

| File | Made by | What it does |
| --- | --- | --- |
| `.pen` | Windows CSEntry, `CSEntry.exe form.ent /pen` | The form itself. Android only loads compiled `.pen` files. |
| `.pff` | You | Points CSEntry at the `.pen` (`Application=.\X.ent`) and the data file (`InputData=.\X.csdb`). Leave out `Lock=CaseListing`, or the New Case button is hidden. |
| `milsat.json` | You | Tells the Milsat map step what to draw. Read from the same folder as the `.pen`. |

CSEntry finds the package by its `.pff`. `milsat.json` is not named in the `.pff`; the app looks for it next to the application.

## milsat.json

```json
{
  "geometry": "polygon",
  "enforceGeofencing": true,
  "caseIdIsRecordNumber": true
}
```

| Key | Values | Default | Controls |
| --- | --- | --- | --- |
| `geometry` | `"point"`, `"line"`, `"polygon"` | `"point"` | What the user draws on the map. |
| `enforceGeofencing` | `true`, `false` | `true` | `true`: a shape is only accepted inside a frame, and only after the device location is known. `false`: those checks are skipped. Use `false` for testing only. |
| `caseIdIsRecordNumber` | `true`, `false` | `false` | `true`: the form uses `milsat.recordId` as its case ID, so the case list can show each case's shape on the map and the add map shows the earlier shapes. Leave it `false` for forms with their own ID scheme. |

A missing file, bad JSON, a wrong value or an unknown key all fall back to the defaults for these three keys. The only other key that is read is `arcgis`, described under [Sending cases to ArcGIS](#sending-cases-to-arcgis). A wrong value there, such as a bad layer address, is reported instead of ignored.

What is **not** in `milsat.json`: the frames. Frame IDs are typed by the user from the case list menu (Frames), kept on the device, per form and per source (LOCI, or one ArcGIS layer and ID field), and can be several, separated by commas.

## How the map step meets the form

1. The user taps **+** in the case list.
2. The Milsat map step runs before the form starts. It loads the form's frames, waits for the device location, then lets the user draw what `geometry` says.
3. On Save, it writes the result into CSEntry's user settings under the `milsat.` prefix.
4. The form starts. The `.pen` logic reads those settings with `loadsetting("milsat.…")` and copies them into fields.

Settings the map step sets:

| Setting | Holds | Set for |
| --- | --- | --- |
| `milsat.recordId` | Next record number for this form (1, 2, 3 …) | Every shape |
| `milsat.frameId` | The frame the shape fell in | Every shape |
| `milsat.geometry` | The shape as GeoJSON | Every shape |
| `milsat.distance` | Metres from the user to the shape | Every shape |
| `milsat.lat`, `milsat.lon` | Position | Points |
| `milsat.area` | Square metres | Polygons |
| `milsat.length` | Metres | Lines |
| `milsat.frame.<name>` | Frame details such as `state`, `lga`, `ward`, `zone` and their codes | When the frame has them |

All values are strings. Use `tonumber()` for numbers.

### Logic in the form

```
PROC RECORD_ID
preproc
    if RECORD_ID = notappl then
        RECORD_ID = tonumber(loadsetting("milsat.recordId"));
    endif;
    noinput;

PROC PLACE_NAME
preproc
    if AREA_M2 = notappl then
        FRAME_ID = loadsetting("milsat.frameId");
        AREA_M2 = tonumber(loadsetting("milsat.area"));
        SHAPE_JSON = loadsetting("milsat.geometry");
    endif;
```

- Assign fields in a field's own `preproc`, not in the form file's `preproc`; the compiler rejects the latter.
- Guard both assignments (`if RECORD_ID = notappl`, `if AREA_M2 = notappl`) so reopening a saved case does not overwrite it with the latest shape.
- Avoid field names that CSPro uses itself, such as `GEOMETRY`, `AREA`, `NAME`.

## Why the case ID is the record number

The map keeps each captured shape on the device, per form, under its record number. The case list finds a case's shape by matching the case ID to that number. That is what powers **View on map** (all records, or one record from its more-vert menu) and what keeps earlier shapes on the map when you add the next one.

This only happens for forms that set `"caseIdIsRecordNumber": true` in `milsat.json` and use `milsat.recordId` as the case ID, as in the logic above. For any other form nothing is stored and nothing is matched by ID; the case list can still show a case that carries its own location.

Housekeeping, for forms that opt in:

- Record numbers only go up. A number is never handed out twice, even after a case is deleted, and new numbers start above the highest case ID already in the form.
- Shapes whose case was deleted or never saved are dropped the next time the case list loads.

## Sending cases to ArcGIS

A form can also send its shapes to an ArcGIS feature layer. Add an `arcgis` object to `milsat.json`:

```json
{
  "geometry": "polygon",
  "caseIdIsRecordNumber": true,
  "arcgis": {
    "layerUrl": "https://services.arcgis.com/<org>/arcgis/rest/services/Cases/FeatureServer/0",
    "keyField": "CASE_KEY",
    "frameIdField": "FRAME_ID",
    "areaField": "AREA_M2",
    "lengthField": "LENGTH_M"
  }
}
```

| Key | Default | Controls |
| --- | --- | --- |
| `layerUrl` | none | The layer to send to. Without it, or a `layer` number on a `serviceUrl` (below), nothing is sent. Must be `https://…/FeatureServer/<n>`. |
| `token` | the build's token | An ArcGIS access token or API key. Optional here: the build can carry one instead (below). |
| `clientId`, `clientSecret` | none | Signs in as an app registered with ArcGIS, in place of a token. The app gets its own tokens and renews them. |
| `tokenUrl` | ArcGIS Online | Where to get those tokens. For ArcGIS Enterprise: `https://<host>/<portal>/sharing/rest/oauth2/token`. |
| `keyField` | `CASE_KEY` | The text field that holds each case's key. |
| `frameIdField`, `areaField`, `lengthField` | none | Fields that get the frame ID, the area in square metres and the length in metres. A field that is left out is not sent. |
| `objectIdField` | `OBJECTID` | The layer's object ID field. |

The token is not entered on the phone. It comes from `arcgis.token` in the `arcgis` object of `milsat.json`, or else from the build: put `arcgis.token=<token>` in `local.properties` (or pass `-Parcgis.token=…`) when building the Milsat flavor. A token in `milsat.json` travels in the package to every phone, so prefer a key limited to this layer. The same goes for `clientSecret`: anyone who has the package can read it. Register an ArcGIS app that can reach only the layers this form uses.

`clientId`, `clientSecret` and `tokenUrl` go in the `arcgis` object for every layer, or in the `cases` or `frames` block for that one. A block's own `token` is used in place of a client id set for every layer. If one block has both, the client id is used. When a client id or secret is set, the build's token is not used.

### Matching form items to layer columns

When `arcgis` (or `arcgis.cases`) names a layer, each case's answers travel with its shape. An item in the form's dictionary goes to the layer column with the same name, ignoring case. Only single-answer text and numeric items on the first level are read; repeating items, other kinds and deeper levels are not.

Before anything is sent, the form is checked against the layer's columns. If an item has the wrong type (text in a number column, a decimal in a whole-number column), is longer than the column, or the layer has a required column the form lacks, the toast lists the problem and nothing is sent. Then each case is checked again with its own values. A case that fails is marked refused, and the toast shows the first reason. It is sent once it is corrected. An item with no column of its name is not sent; the toast after a send names the first three, so a misspelled name is seen.

Two optional keys in the `cases` block:

| Key | Default | Controls |
| --- | --- | --- |
| `columns` | none | Renames an item to a column when the names differ: `{ "ST_NAME": "OWNER" }`. It wins over the name match. |
| `dryRun` | `false` | When `true`, checks the form against the layer and reports, and sends nothing. |

### Layers on one service

Frames, cases and any other layer can sit on one ArcGIS service, each with its own layer or table number. Give the service once and name each layer by number:

```json
{
  "arcgis": {
    "serviceUrl": "https://services.arcgis.com/<org>/arcgis/rest/services/Census/FeatureServer",
    "frames": { "layer": "0", "idField": "frame_id" },
    "cases":  { "layer": "2", "keyField": "CASE_KEY", "areaField": "AREA_M2" }
  }
}
```

When the frames and the cases are on different services or servers, leave out `serviceUrl` and give each block its own `layerUrl`. Each block can also have its own `token`, or its own `clientId` and `clientSecret`:

```json
{
  "geometry": "point",
  "caseIdIsRecordNumber": true,
  "arcgis": {
    "frames": {
      "layerUrl": "https://services.arcgis.com/<org>/arcgis/rest/services/Frames/FeatureServer/1",
      "idField": "FRAME_ID",
      "token": "<token for the frames layer>"
    },
    "cases": {
      "layerUrl": "https://services.arcgis.com/<other org>/arcgis/rest/services/Cases/FeatureServer/0",
      "keyField": "CASE_KEY",
      "token": "<token for the cases layer>"
    }
  }
}
```

Each block takes either `layer` (a number on `serviceUrl`) or a full `layerUrl`, so a layer on another service works too. The older form, with `layerUrl` and the field keys directly under `arcgis`, still sends cases. Layers are named by number only; a name is not looked up.

### Loading frames from ArcGIS

By default a form's frames come from LOCI. With an `arcgis.frames` block they come from a polygon layer instead.

| Key | Default | Controls |
| --- | --- | --- |
| `layer` or `layerUrl` | none | The frames layer. Without one, frames come from LOCI. |
| `idField` | `frame_id` | The field that holds each frame's ID. |
| `token` | the `arcgis` token, else the build's | Optional. `""` means no token, for a layer that is public. |

```json
{
  "geometry": "point",
  "arcgis": {
    "frames": {
      "layerUrl": "https://services.arcgis.com/<org>/arcgis/rest/services/Frames/FeatureServer/1",
      "idField": "FRAME_ID",
      "token": ""
    }
  }
}
```

<img src="images/10-arcgis-frame.jpg" alt="Frame 74105 from an ArcGIS layer outlined in blue, with a point placed inside it" width="270" />

`frames` works on its own, without a cases layer. The user still types frame IDs; the app asks the layer for those IDs (200 at a time), shows their polygons and refuses points outside them. An ID the layer has no polygon for is reported and skipped. When the app compares the answer with what was typed, it ignores letter case, and leading zeros in IDs that are all digits. The layer is asked for the ID as it was typed, so a text field must hold it that way. If the ID field is numeric, the app asks again without quotes, for the IDs that are numbers. Layers on one service can use the same IDs for different places, so check the layer number when the wrong outline appears.

### Which token goes where

A token in `milsat.json` is the form's own and goes to the layer it names. The build's token (`arcgis.token` in `local.properties`) is sent only to hosts the build allows: `arcgis.hosts` in `local.properties` or `-Parcgis.hosts=…`, comma separated, default `arcgis.com` (which covers `services.arcgis.com`). A form cannot widen that list, so it cannot send the build's token to a server of its own. For an ArcGIS Enterprise server, add its host to `arcgis.hosts`.

How it works:

- It runs when the case list loads, and only for forms with `"caseIdIsRecordNumber": true`. A shape is sent once its case is saved, so a case that was cancelled is never sent.
- Each shape is sent with the frame ID, area and length, under the key `<install id>-<record number>`. The install id is made once per phone and form, so two phones never send the same key. The answers that match a column are sent with it (see "Matching form items to layer columns").
- An edited case is sent again and updates its own row. The app keeps a fingerprint of what each case sent (answers, shape, frame, layer and column names) and compares it each time the case list loads. When nothing changed, no request is made.
- An answer that was emptied is emptied on the layer too. A column that cannot be empty and has a default keeps the value it has.
- After an update from a version that kept no fingerprints, every case is sent once more, as an update.
- A case deleted in CSEntry stays on the layer. A column added to the layer later is filled only for cases that are sent after that.
- Sending again is safe: a key that the layer already holds is updated, never added twice.
- Without a connection, shapes wait and are tried again the next time the case list loads. A short message shows how many were sent, refused or are waiting.

  <img src="images/11-sent-to-arcgis.png" alt="The list of cases with the message 1 sent to ArcGIS" width="270" />

- A case the layer refuses is tried again when it is corrected, and once each time the app starts, in case the layer was put right. If the layer refuses the token or the client secret, everything waits until the build or `milsat.json` has a new one.
- Cases are read on CSEntry's own engine thread, one at a time. If the engine is busy for 10 seconds, the rest are left for the next time the list loads.
- The layer must be reachable over https.

## Delivering a package

Either of these:

- **Copy the folder** into the app's `files/csentry/` folder on the device. CSEntry scans its subfolders for `.pff` files. On an emulator: `adb push MilsatPolygon <app files>/csentry/` then `chmod -R 777` on the folder.
- **Open the `.pff` with a file intent.** The app accepts `VIEW` on `file://` URIs ending in `.pff`. From adb:

  ```
  adb shell "am start -a android.intent.action.VIEW \
    -d file://localhost/<path to>/MILSAT_POLYGON.pff \
    -t text/plain gov.census.cspro.csentry.milsat"
  ```

  Use a real MIME type and a host in the URI (`file://localhost/…`); `*/*` and `file:///…` do not resolve.

CSEntry cannot import a zip. Unzip first.

## Building the `.pen`

The `ci/build-pen` branch builds sample packages on a Windows runner (CSEntry unpacks from the CSPro installer, then `CSEntry.exe form.ent /pen`). It produces `MilsatListing.zip`, `MilsatPolygon.zip` and `MilsatLine.zip` as the `test-pen-files` artifact. The source of the polygon and line forms is in `forms/` on that branch.
