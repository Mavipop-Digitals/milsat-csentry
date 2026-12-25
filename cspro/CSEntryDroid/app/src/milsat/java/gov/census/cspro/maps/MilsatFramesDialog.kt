package gov.census.cspro.maps

import android.app.Activity
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText

/** Asks for the frames of the open form: IDs separated by commas, so adding, updating and removing are all one edit. */
object MilsatFramesDialog {
    fun show(
        activity: Activity,
        applicationDirectory: String?,
        message: String? = null,
        allowEmpty: Boolean = true,
        onCancel: () -> Unit = {},
        onSaved: (List<String>) -> Unit,
    ) {
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            hint = "1889249, 1889250"
            setText(MilsatFrames.format(MilsatFrames.load(activity, applicationDirectory)))
            setSelection(text.length)
        }
        AlertDialog.Builder(activity)
            .setTitle("Frames for this form")
            .setMessage(message ?: "Enter one or more frame IDs, separated by commas. Points can only be placed inside these frames.")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel") { _, _ -> onCancel() }
            .create()
            .also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val parsed = MilsatFrames.parse(input.text)
                        when {
                            parsed.invalid.isNotEmpty() -> input.error = "Letters and digits only: " + parsed.invalid.joinToString(", ")
                            parsed.ids.isEmpty() && !allowEmpty -> input.error = "Enter at least one frame ID."
                            else -> {
                                MilsatFrames.save(activity, applicationDirectory, parsed.ids)
                                dialog.dismiss()
                                onSaved(parsed.ids)
                            }
                        }
                    }
                }
            }
            .show()
    }
}
