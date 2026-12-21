package com.evexhaust.android.audio

import android.media.AudioDeviceInfo
import android.media.AudioRouting
import android.os.Handler
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

internal fun createTestAudioDevice(
    id: Int,
    type: Int,
    productName: String,
): AudioDeviceInfo {
    val device = AudioDeviceInfoBuilder.newBuilder()
        .setType(type)
        .build()
    val port = ReflectionHelpers.getField<Any>(device, "mPort")
    ReflectionHelpers.setField(port, "mName", productName)
    val handle = ReflectionHelpers.getField<Any>(port, "mHandle")
    ReflectionHelpers.setField(handle, "mId", id)
    return device
}

internal class FakeAudioRouting : AudioRouting {
    private val listeners = CopyOnWriteArrayList<AudioRouting.OnRoutingChangedListener>()

    @Volatile
    private var preferred: AudioDeviceInfo? = null

    @Volatile
    private var routed: AudioDeviceInfo? = null

    val registeredListenerCount: Int
        get() = listeners.size

    override fun setPreferredDevice(deviceInfo: AudioDeviceInfo?): Boolean {
        preferred = deviceInfo
        return true
    }

    override fun getPreferredDevice(): AudioDeviceInfo? = preferred

    override fun getRoutedDevice(): AudioDeviceInfo? = routed

    override fun addOnRoutingChangedListener(
        listener: AudioRouting.OnRoutingChangedListener?,
        handler: Handler?,
    ) {
        if (listener != null) {
            listeners.addIfAbsent(listener)
        }
    }

    override fun removeOnRoutingChangedListener(
        listener: AudioRouting.OnRoutingChangedListener?,
    ) {
        if (listener != null) {
            listeners.remove(listener)
        }
    }

    fun setRoutedDeviceWithoutCallback(device: AudioDeviceInfo?) {
        routed = device
    }

    fun emitRoutingChanged(device: AudioDeviceInfo?) {
        routed = device
        for (listener in listeners) {
            listener.onRoutingChanged(this)
        }
    }
}

internal class FakeAudioSink(
    override val config: AudioTrackConfig = AudioTrackConfig(),
    private val pauseException: RuntimeException? = null,
) : AudioSink {
    val fakeRouting = FakeAudioRouting()

    override val bufferSizeBytes: Int = config.computeBufferSizeBytes(0)
    override val routing: AudioRouting
        get() = fakeRouting

    private val lock = ReentrantLock()
    private val writeOccurred = lock.newCondition()
    private val writePermits = Semaphore(0)
    private val writtenCount = AtomicInteger(0)

    val writtenBlocks = CopyOnWriteArrayList<ShortArray>()
    val lifecycleEvents = CopyOnWriteArrayList<String>()
    val appliedBoostGainsMb = CopyOnWriteArrayList<Int>()

    override fun setOutputBoostGainMb(gainMb: Int) {
        appliedBoostGainsMb.add(gainMb)
    }

    override fun play() {
        lifecycleEvents.add("play")
        try {
            writePermits.acquire()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    override fun write(pcm: ShortArray, offsetInShorts: Int, sizeInShorts: Int): Int {
        val copy = pcm.copyOfRange(offsetInShorts, offsetInShorts + sizeInShorts)
        lock.withLock {
            writtenBlocks.add(copy)
            writtenCount.incrementAndGet()
            writeOccurred.signalAll()
        }
        try {
            writePermits.acquire()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return -1
        }
        return sizeInShorts
    }

    override fun pause() {
        lifecycleEvents.add("pause")
        pauseException?.let { throw it }
    }

    override fun flush() {
        lifecycleEvents.add("flush")
    }

    override fun release() {
        lifecycleEvents.add("release")
    }

    fun permitAndAwaitWrites(count: Int, timeoutMs: Long = 2_000L): List<ShortArray> {
        val startIndex = writtenCount.get()
        val targetCount = startIndex + count
        writePermits.release(count)
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        lock.withLock {
            while (writtenCount.get() < targetCount) {
                val remaining = deadlineNanos - System.nanoTime()
                if (remaining <= 0L) {
                    throw AssertionError(
                        "Timed out waiting for $count writes (have ${writtenCount.get()}, want $targetCount)",
                    )
                }
                writeOccurred.awaitNanos(remaining)
            }
            return writtenBlocks.subList(startIndex, targetCount).toList()
        }
    }
}
