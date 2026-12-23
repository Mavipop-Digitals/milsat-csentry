package gov.census.cspro.maps

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import gov.census.cspro.engine.ActionInvokerListener
import gov.census.cspro.engine.EngineInterface
import gov.census.cspro.engine.EngineMessage
import gov.census.cspro.engine.Messenger
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The engine cannot be asked now: a dialog or a case holds its thread, or another form has been opened. */
class MilsatEngineBusyException(message: String = "The engine is busy.") : Exception(message)

/** Where a case's answers and the form's dictionary come from. The engine in the app; a fake in tests. */
interface MilsatCaseSource {
    /** The dictionary as the engine reports it, or null when it cannot be read. Throws [MilsatEngineBusyException]. */
    fun dictionary(): String?

    /** One case's answers, or null when it cannot be read. Throws [MilsatEngineBusyException]. */
    fun readCase(key: String): String?
}

/**
 * Asks the CSPro engine through its action invoker. The message shape is the engine's own: an outer "execute" action whose
 * arguments are a JSON string holding the inner action. A message of any other shape aborts the process, so nothing else is built here.
 */
class MilsatCaseEngine(context: Context) {
    private val app = context.applicationContext
    private var controller: Int? = null
    @Volatile private var listener: ActionInvokerListener? = null

    private fun ready(): Boolean {
        if (listener != null) return true
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            runCatching { listener = ActionInvokerListener(WebView(app)) }
            latch.countDown()
        }
        val arrived = try { latch.await(5, TimeUnit.SECONDS) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); false }
        return arrived && listener != null
    }

    /** Runs [work] on the engine's own thread, after what it is doing now, so a read never overlaps a case that is being opened or saved. */
    private fun <T> onEngineThread(work: () -> T): T {
        val task = FutureTask(work)
        Messenger.getInstance().sendMessage(object : EngineMessage() { override fun run() = task.run() })
        try {
            return task.get(10, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } catch (e: TimeoutException) {
            task.cancel(false)
            throw MilsatEngineBusyException()
        }
    }

    /** Reads one form only. The engine holds one form at a time, so once another is open this must not read that one's cases. */
    fun forForm(applicationDirectory: String?): MilsatCaseSource = Form(applicationDirectory)

    private fun execute(form: String?, action: String, arguments: JSONObject): String? {
        val active = if (ready()) listener else null
        if (active == null) return null
        return onEngineThread { ask(active, form, action, arguments) }
    }

    private fun ask(active: ActionInvokerListener, form: String?, action: String, arguments: JSONObject): String? {
        val engine = EngineInterface.getInstance()?.takeIf { it.isApplicationOpen } ?: return null
        if (engine.applicationDirectory != form) throw MilsatEngineBusyException("Another form is open.")
        val key = controller ?: engine.actionInvokerCreateWebController(null).takeIf { it >= 0 }?.also { controller = it } ?: return null
        val inner = JSONObject().put("action", action).put("arguments", arguments).toString()
        val message = JSONObject().put("action", EXECUTE).put("accessToken", engine.oldCSProJavaScriptInterfaceGetAccessToken()).put("arguments", inner).toString()
        return runCatching { engine.actionInvokerProcessMessage(key, active, message, false, false) }.getOrNull()
    }

    private inner class Form(private val applicationDirectory: String?) : MilsatCaseSource {
        private var dictionaryName: String? = null

        override fun dictionary(): String? = execute(applicationDirectory, "Dictionary.getDictionary", JSONObject()).also { text ->
            MilsatCaseValues.dictionaryName(text)?.let { dictionaryName = it }
        }

        override fun readCase(key: String): String? {
            val name = dictionaryName ?: dictionary().let { dictionaryName } ?: return null
            return execute(applicationDirectory, "Data.readCase", JSONObject().put("dataId", name).put("key", key))
        }
    }

    private companion object { const val EXECUTE = 11276 }
}
