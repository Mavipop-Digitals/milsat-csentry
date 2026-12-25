# Using the Milsat map in CSEntry

CSEntry Milsat is a version of CSEntry that adds a satellite map step before a new case starts. You pick the exact spot on the map, inside your own frame, and the form opens with that location already filled in.

This guide shows how to use it, step by step, and how to set up a form so it can use the location.

## Before you start

- The **CSEntry Milsat** app installed on the phone. It installs next to the normal CSEntry and does not replace it.
- The **frame ID** (or IDs) you were assigned. A frame ID is made of letters and digits only, for example `1889249`.
- **Location turned on** for the app, and an **internet connection** when you open the map.
- You must be **standing inside your frame** when you add a case. The map checks this.

## How to use it

### 1. Open your form

Open CSEntry Milsat and tap your form in the list.

<img src="images/01-app-list.png" alt="The list of forms on the phone" width="270" />

### 2. Set your frames (first time only)

On the list of cases, tap the three dots at the top right and choose **Frames**. It sits with the other options such as *Sort Alphabetically*.

<img src="images/02-case-list-menu.png" alt="The case list menu with the Frames option" width="270" />

Type your frame ID. If you have more than one, separate them with commas, like `1889249, 1889250`. Tap **Save**.

<img src="images/03-frames-dialog.png" alt="The Frames box with two frame IDs typed" width="270" />

- The frames belong to **this form only**. Each form keeps its own list.
- To **add** a frame, open **Frames** again and type it at the end of the list.
- To **remove** a frame, delete its ID from the list.
- Only letters and digits are allowed. The box tells you if something is wrong.

If you tap **Add** before you have saved any frames, this same box opens first.

### 3. Tap Add

Tap the green **+** button on the list of cases. The app loads your frames.

<img src="images/04-loading-frames.png" alt="The loading frames screen" width="270" />

If a frame ID cannot be found, the app tells you which one. The frames that were found still load.

### 4. Wait while your location is found

A box says **Getting your location…**. It closes by itself when your location is known. This is needed because the map only lets you place a point when you are inside your frame.

<img src="images/05-getting-location.jpg" alt="The Getting your location box over the map" width="270" />

If your location cannot be found, the box offers **Try again** or **Cancel**.

### 5. Find your spot on the map

The map shows satellite imagery with your frames outlined in blue. Your frames are the ones you saved in step 2, so there is nothing to switch on the map itself.

<img src="images/06-map-ready.jpg" alt="The map with the frame outlined in blue" width="270" />

### 6. Place the point and save

Tap inside the blue outline where the building or place is. A numbered marker appears and **Save** turns on. Tap **Save**.

<img src="images/07-point-placed.jpg" alt="A marker placed inside the frame with Save enabled" width="270" />

### 7. Fill in the form

The form opens with the frame and the location already there, so you do not type them. Carry on with the questions as usual.

<img src="images/08-values-in-the-form.png" alt="The form opening with the frame and location" width="270" />

<img src="images/09-next-question.png" alt="The next question of the form" width="270" />

## When the map says no

| Message | What it means | What to do |
| --- | --- | --- |
| User location not set | The phone has not found your location yet. | Wait for the location box to finish, or turn location on and try again. |
| This point is not within your work area | The spot you tapped is outside your frames. | Tap inside the blue outline, or add the right frame in **Frames**. |
| You cannot add geometry because you are not within your work area | The phone shows you are outside your frame. | Walk into your frame and try again. |
| No frame found for: … | That frame ID does not exist. | Check the ID with whoever gave it to you. |
| No case was added because the map step was cancelled | You left the map without saving. | Tap **Add** again. |

## Setting up a form

This part is for whoever prepares the forms.

### What the form can use

After the user taps **Save**, these values are available to the form. A form reads one with `loadsetting("name")`, for example `loadsetting("milsat.lat")`. Every value is text.

| Name | What it holds |
| --- | --- |
| `milsat.frameId` | The frame the point is in. |
| `milsat.lat`, `milsat.lon` | The point's latitude and longitude. |
| `milsat.geometry` | The saved shape, for forms that keep it. |
| `milsat.distance` | How far the phone was from the point, in metres. |
| `milsat.area` | The area in square metres, when a polygon is drawn. |
| `milsat.frame.state`, `milsat.frame.stateCode` | State name and code, for example `LAGOS`, `36`. |
| `milsat.frame.lga`, `milsat.frame.lgaCode` | Local government area and code, for example `IKEJA`, `938`. |
| `milsat.frame.ward`, `milsat.frame.wardCode` | Ward name and code. |
| `milsat.frame.zone`, `milsat.frame.zoneCode` | Zone name and code. |

The names of your form's own fields do not have to match these. The form decides which field takes which value.

> **Tip**
> Fill the fields from inside the field's own logic, and skip the form's own location question when latitude and longitude are already filled. The sample form described at the end of this section does exactly this.

### Choose what the user draws

Add a small file called `milsat.json` next to the form. Every line is optional.

```json
{ "geometry": "point", "enforceGeofencing": true }
```

| Setting | Choices | If left out |
| --- | --- | --- |
| `geometry` | `point`, `line` or `polygon` | `point` |
| `enforceGeofencing` | `true` (must be inside the frame) or `false` | `true` |

### Use your own ArcGIS

A form can load its frames from your organisation's ArcGIS, send each saved case to it, or both. The person using the phone follows the same steps as above. Without these settings, frames come from LOCI and nothing is sent.

**Load frames from ArcGIS.** Name the layer that holds the frames, and the column with each frame's ID:

```json
{
  "geometry": "point",
  "arcgis": {
    "frames": {
      "layerUrl": "https://services.arcgis.com/<org>/arcgis/rest/services/Frames/FeatureServer/1",
      "idField": "FRAME_ID"
    }
  }
}
```

The user types an ID from that layer in **Frames**, and its outline appears on the map. A form that used LOCI frames before asks for frames again, because each source keeps its own list.

<img src="images/10-arcgis-frame.jpg" alt="Frame 74105 from an ArcGIS layer outlined in blue, with a point placed inside it" width="270" />

The number at the end of the address picks the layer. One service often holds several layers, such as wards and enumeration areas, that use the same IDs for different places. If the wrong place appears, check that number first.

**Send cases to ArcGIS.** Add a `cases` block next to `frames`, and set `caseIdIsRecordNumber`:

```json
{
  "geometry": "point",
  "caseIdIsRecordNumber": true,
  "arcgis": {
    "cases": {
      "layerUrl": "https://services.arcgis.com/<org>/arcgis/rest/services/Cases/FeatureServer/0",
      "keyField": "CASE_KEY"
    }
  }
}
```

When a case is saved, its shape goes to the layer, together with the answers that have a column of the same name. A short message says how many were sent.

<img src="images/11-sent-to-arcgis.png" alt="The list of cases with the message 1 sent to ArcGIS" width="270" />

- With no connection, cases wait on the phone. They are sent the next time the list of cases opens with a connection.
- A case you edit is sent again and updates its own row. A case you delete stays in ArcGIS.
- `caseIdIsRecordNumber` needs a form that uses the record number as its case ID. The technical notes show the form logic.

**Use a different address for each.** The frames and the cases do not have to be in the same place. `frames` has its own `layerUrl` and `cases` has its own, and they can be on different services or belong to different organisations:

```json
{
  "geometry": "point",
  "caseIdIsRecordNumber": true,
  "arcgis": {
    "frames": {
      "layerUrl": "https://services.arcgis.com/<org>/arcgis/rest/services/Frames/FeatureServer/1",
      "idField": "FRAME_ID"
    },
    "cases": {
      "layerUrl": "https://services.arcgis.com/<other org>/arcgis/rest/services/Cases/FeatureServer/0",
      "keyField": "CASE_KEY"
    }
  }
}
```

If you leave out `frames`, frames come from LOCI and only the cases go to ArcGIS. If you leave out `cases`, only the frames come from ArcGIS. The app reads frames and sends cases. It does not show other ArcGIS layers, such as buildings, on the map.

A layer that is not public also needs a token or a client ID and secret. Those settings, matching form items to columns, and a trial run that sends nothing are in the [technical notes](technical.md#sending-cases-to-arcgis).

### Get the form onto the phone

CSEntry on Android runs **compiled forms** (`.pen` files). They are made with the Windows version of CSPro, then sent to the phone the usual CSEntry way: from the app menu, **Add Application**, then CSWeb server, Dropbox, FTP server or a QR code.

A package is one folder:

```
MyForm/
├─ MyForm.pen
├─ MyForm.pff
└─ milsat.json   (optional)
```

### Try it with the sample form

The team has a sample form, **Milsat Listing test**, that already uses the map step. Its test frame is **1889249** (Ikeja, Lagos). Open it, set that frame, tap **Add**, place a point and save: the form shows the frame and location it received.

## Good to know

- You place a **point**. Moving an existing marker and editing a shape's corners are not available yet.
- Frames are saved **on the phone**, per form. Reinstalling the app clears them.
- The frames are loaded each time you tap **Add**, so you need a connection at that moment.
- The app does not show where the frames come from. It can be LOCI or your organisation's own ArcGIS; the steps are the same.
