package gov.census.cspro.engine.functions

import android.app.Activity
import android.content.Intent
import gov.census.cspro.engine.EngineInterface
import gov.census.cspro.engine.Messenger
import org.json.JSONObject

/**
 * Runs the map flavor's screen before a new case starts and stores the values it returns as settings,
 * which the form reads with loadsetting. Called on the engine thread.
 */
object AddFlowFunction {
    /** Result extra: a JSON object of setting key to string value. */
    const val EXTRA_VALUES = "values"

    /** Returns true when the user finished the flow and the case may start. */
    fun run(activity: Activity, intent: Intent): Boolean {
        val values = Messenger.getInstance().runObjectEngineFunction(object : EngineFunction {
            override fun runEngineFunction(activity: Activity?) {
                val host = activity ?: return Messenger.getInstance().engineFunctionComplete(null)
                Messenger.getInstance().startActivityForResultFromEngineFunction(host, { result ->
                    val json = if (result.resultCode == Activity.RESULT_OK) result.data?.getStringExtra(EXTRA_VALUES) else null
                    Messenger.getInstance().engineFunctionComplete(json)
                }, intent)
            }
        }) as? String ?: return false

        saveSettings(JSONObject(values))
        return true
    }

    private fun saveSettings(values: JSONObject) {
        for (key in values.keys()) EngineInterface.getInstance().setUserSetting(key, values.getString(key))
    }
}
