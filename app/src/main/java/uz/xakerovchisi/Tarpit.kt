package uz.xakerovchisi

import java.net.Socket
import java.util.Random
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Hujumchini sekin javoblar bilan ushlab turadi. */
object Tarpit {
    private const val MAX_ACTIVE = 20
    private val active = AtomicInteger(0)

    fun hold(socket: Socket, maxSeconds: Int = 300): Boolean {
        if (active.incrementAndGet() > MAX_ACTIVE) {
            active.decrementAndGet()
            return false
        }
        thread(isDaemon = true) {
            try {
                socket.soTimeout = 0
                val out = socket.getOutputStream()
                val rnd = Random()
                val end = System.currentTimeMillis() + maxSeconds * 1000L
                while (System.currentTimeMillis() < end && !socket.isClosed) {
                    out.write("X-${rnd.nextInt(99999)}\r\n".toByteArray())
                    out.flush()
                    Thread.sleep(10_000)
                }
            } catch (e: Exception) {
                // ulanish uzildi
            } finally {
                try { socket.close() } catch (e: Exception) {}
                active.decrementAndGet()
            }
        }
        return true
    }
}

private val blockingActive = java.util.concurrent.atomic.AtomicInteger(0)

/** Joriy oqimda ulanishni sekin javoblar bilan ushlab turadi (oxirida o'zi qaytadi). */
fun Tarpit.holdBlocking(socket: Socket, maxSeconds: Int = 120) {
    if (blockingActive.incrementAndGet() > 20) {
        blockingActive.decrementAndGet()
        return
    }
    try {
        val out = socket.getOutputStream()
        val rnd = Random()
        val end = System.currentTimeMillis() + maxSeconds * 1000L
        while (System.currentTimeMillis() < end && !socket.isClosed) {
            out.write("X-${rnd.nextInt(99999)}\r\n".toByteArray())
            out.flush()
            Thread.sleep(10_000)
        }
    } catch (e: Exception) {
    } finally {
        blockingActive.decrementAndGet()
    }
}
