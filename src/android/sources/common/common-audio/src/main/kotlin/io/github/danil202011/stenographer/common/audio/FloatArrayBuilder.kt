package io.github.danil202011.stenographer.common.audio

/** Растущий FloatArray без боксинга. */
internal class FloatArrayBuilder(initialCapacity: Int) : FloatSampleSink {
    private var data = FloatArray(initialCapacity)
    private var size = 0

    override fun add(value: Float) {
        if (size == data.size) data = data.copyOf(maxOf(1, data.size * 2))
        data[size++] = value
    }

    fun finish(): FloatArray = if (size == data.size) data else data.copyOf(size)
}
