# Adhoc Site Reports for Android

The app runs offline on Android 9 or later. Install **Adhoc Site Reports.apk**, open the app, and work through the six tabs.

1. **Details** covers the report date, serial number, client, facility and location.
2. **Checklist** covers job type, visit, alarm and firefighting systems, interfaces and equipment details. Tap a group title to collapse or expand it. The count shows how many options are selected.
3. **Materials** has separate lists for existing, replaced and required materials. Start typing a description to see suggestions from the site report equipment list. Custom descriptions are accepted. Tap **+ Add material** to start the next item or **Done** to finish. Tap a compact row to edit it, or a category heading to hide or show its list.
4. **Remarks** accepts multiple entries. Use **+ Add remark** for each new entry. Tap a numbered remark to reopen it.
5. **Photos** accepts camera photos or multiple images picked from the phone. Tap any thumbnail for a larger view. Each image gets a separate PDF page and keeps its original proportions.
6. **Sign-off** fills the technician's or engineer's mobile number when you choose their saved contact. Contacts are stored separately by role on this phone when previewing or starting a new report. New installations start with an empty directory. Both staff dates follow the Details date until edited individually. Type a date or select Pick date. Use report date restores synchronization. Use **Capture client signature** to sign on the phone.

Select **Export PDF** to preview the report. Pinch the page to zoom, then drag the page to pan. Tap a highlighted field, checkbox, remark, or material cell to edit it. Use **Add row** to add a remark or material entry. Tap the signature to show its movement controls. Tap outside it to return to normal viewing. Drag the selected signature to move it, pinch over it to resize it, or choose **Move here**. **Edit report** returns to the full form, and **Save PDF** saves the finished report. The active draft is saved automatically on the device.

Scroll through the PDF or drag the signature to the top or bottom edge to move between pages. Move to last page jumps directly to the final sheet. The PDF keeps the Word form's fixed fields and checkboxes. Material Existing has two side-by-side sets of input columns with at least five slots each, numbered down the left and then down the right. Required and replaced materials each have a separate full-width table. Required and replaced tables appear only when populated. Replaced items also include Observation and Reason for damage. Export the current report before using **New** to clear it.

## Source and build

The field labels, logo and material suggestions come from the site service report templates and the desktop checkbox tool. The Android app uses native Android controls and PDF generation. Reports work offline. At launch the app checks the latest public GitHub release (tag format v1.14) and opens the release page on request. No report or contact data is sent.

On Windows, run **Build APK.ps1** with the JDK home, the Android 35 platform JAR, the Android SDK Build Tools 35 directory and a writable build directory. The pilot signing key is created in that build directory. Keep it available for updates to this pilot installation. A managed production build should be signed with the company’s release key.
