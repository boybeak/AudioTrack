package com.github.boybeak.fltwgt.audiotrack

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.sin

class AudioTrackManager private constructor() {
    
    companion object {
        @Volatile
        private var instance: AudioTrackManager? = null
        
        fun getInstance(): AudioTrackManager {
            return instance ?: synchronized(this) {
                instance ?: AudioTrackManager().also { instance = it }
            }
        }
    }
    
    // AudioTrack配置参数
    data class AudioConfig(
        val sampleRate: Int = 44100,
        val channelConfig: Int = AudioFormat.CHANNEL_OUT_MONO,
        val audioFormat: Int = AudioFormat.ENCODING_PCM_16BIT,
        val bufferSizeInBytes: Int = AudioTrack.getMinBufferSize(
            44100,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ),
        val mode: Int = AudioTrack.MODE_STREAM,
        val streamType: Int = AudioManager.STREAM_MUSIC
    )
    
    private var audioTrack: AudioTrack? = null
    private var audioConfig = AudioConfig()
    private var isPlaying = false
    private var playbackJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default)
    
    /**
     * 初始化AudioTrack
     */
    fun initialize(config: AudioConfig = AudioConfig()): Boolean {
        release() // 先释放之前的资源
        
        audioConfig = config
        
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                // Android 6.0+ 使用Builder方式
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                
                val format = AudioFormat.Builder()
                    .setEncoding(config.audioFormat)
                    .setSampleRate(config.sampleRate)
                    .setChannelMask(config.channelConfig)
                    .build()
                
                audioTrack = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(config.bufferSizeInBytes)
                    .setTransferMode(config.mode)
                    .build()
            } else {
                // 旧版本兼容方式
                audioTrack = AudioTrack(
                    config.streamType,
                    config.sampleRate,
                    config.channelConfig,
                    config.audioFormat,
                    config.bufferSizeInBytes,
                    config.mode
                )
            }
            
            // 设置音量
            audioTrack?.setVolume(AudioTrack.getMaxVolume())
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
    
    /**
     * 播放PCM数据
     */
    fun playPcmData(pcmData: ByteArray, offset: Int = 0, size: Int = pcmData.size) {
        if (audioTrack?.state != AudioTrack.STATE_INITIALIZED) {
            initialize()
        }
        
        stopPlayback()
        isPlaying = true
        
        playbackJob = scope.launch {
            audioTrack?.play()
            
            var written = 0
            val bufferSize = audioConfig.bufferSizeInBytes
            
            while (isPlaying && written < size) {
                val remaining = size - written
                val toWrite = minOf(bufferSize, remaining)
                
                if (toWrite > 0) {
                    val writeResult = audioTrack?.write(
                        pcmData, written, toWrite
                    ) ?: 0
                    
                    if (writeResult < 0) {
                        // 写入错误处理
                        when (writeResult) {
                            AudioTrack.ERROR_INVALID_OPERATION -> {
                                println("ERROR: Invalid operation")
                                break
                            }
                            AudioTrack.ERROR_BAD_VALUE -> {
                                println("ERROR: Bad value")
                                break
                            }
                            AudioTrack.ERROR_DEAD_OBJECT -> {
                                println("ERROR: Dead object")
                                break
                            }
                            else -> {
                                println("ERROR: Unknown error $writeResult")
                                break
                            }
                        }
                    }
                    
                    written += writeResult
                }
            }
            
            // 等待播放完成（仅对MODE_STATIC有效）
            if (audioConfig.mode == AudioTrack.MODE_STATIC) {
                audioTrack?.play()
                while (isPlaying && audioTrack?.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    Thread.sleep(100)
                }
            }
        }
    }
    
    /**
     * 流式播放（持续生成音频）
     */
    fun startStreaming(
        audioGenerator: (buffer: ShortArray, sampleRate: Int) -> Unit
    ) {
        if (audioTrack?.state != AudioTrack.STATE_INITIALIZED) {
            initialize()
        }
        
        stopPlayback()
        isPlaying = true
        
        playbackJob = scope.launch {
            audioTrack?.play()
            
            val bufferSize = audioConfig.bufferSizeInBytes / 2 // 16-bit = 2 bytes
            val buffer = ShortArray(bufferSize)
            
            while (isPlaying) {
                // 生成音频数据
                audioGenerator(buffer, audioConfig.sampleRate)
                
                // 写入音频数据
                val writeResult = audioTrack?.write(buffer, 0, buffer.size) ?: 0
                
                if (writeResult < 0) {
                    // 处理写入错误
                    handleWriteError(writeResult)
                    break
                }
                
                // 检查是否写入完整
                if (writeResult < buffer.size) {
                    println("Warning: Incomplete write: $writeResult of ${buffer.size}")
                }
            }
        }
    }
    
    /**
     * 播放正弦波
     */
    fun playSineWave(frequency: Double, duration: Long = 0) {
        startStreaming { buffer, sampleRate ->
            var phase = 0.0
            val phaseIncrement = 2.0 * Math.PI * frequency / sampleRate
            
            for (i in buffer.indices) {
                val sample = sin(phase) * 32767
                buffer[i] = sample.toInt().toShort()
                phase += phaseIncrement
                
                if (phase > 2 * Math.PI) {
                    phase -= 2 * Math.PI
                }
            }
        }
        
        // 如果指定了时长，自动停止
        if (duration > 0) {
            scope.launch {
                kotlinx.coroutines.delay(duration)
                stopPlayback()
            }
        }
    }
    
    /**
     * 播放白噪声
     */
    fun playWhiteNoise() {
        startStreaming { buffer, _ ->
            for (i in buffer.indices) {
                buffer[i] = (Math.random() * 65536 - 32768).toInt().toShort()
            }
        }
    }
    
    /**
     * 暂停播放
     */
    fun pause() {
        audioTrack?.pause()
        isPlaying = false
    }
    
    /**
     * 恢复播放
     */
    fun resume() {
        if (audioTrack?.playState == AudioTrack.PLAYSTATE_PAUSED) {
            audioTrack?.play()
            isPlaying = true
        }
    }
    
    /**
     * 停止播放
     */
    fun stopPlayback() {
        isPlaying = false
        playbackJob?.cancel()
        audioTrack?.stop()
    }
    
    /**
     * 设置音量
     */
    fun setVolume(volume: Float): Boolean {
        return if (volume in 0.0f..1.0f) {
            audioTrack?.setVolume(volume) == AudioTrack.SUCCESS
        } else {
            false
        }
    }
    
    /**
     * 获取当前播放位置（毫秒）
     */
    fun getPlaybackHeadPositionInMillis(): Long {
        return audioTrack?.let {
            (it.playbackHeadPosition * 1000L) / audioConfig.sampleRate
        } ?: 0L
    }
    
    /**
     * 释放资源
     */
    fun release() {
        stopPlayback()
        audioTrack?.release()
        audioTrack = null
    }
    
    /**
     * 获取AudioTrack状态
     */
    fun getState(): String {
        return audioTrack?.let {
            when (it.state) {
                AudioTrack.STATE_INITIALIZED -> "INITIALIZED"
                AudioTrack.STATE_NO_STATIC_DATA -> "NO_STATIC_DATA"
                AudioTrack.STATE_UNINITIALIZED -> "UNINITIALIZED"
                else -> "UNKNOWN"
            }
        } ?: "NULL"
    }
    
    /**
     * 获取播放状态
     */
    fun getPlayState(): String {
        return audioTrack?.let {
            when (it.playState) {
                AudioTrack.PLAYSTATE_PLAYING -> "PLAYING"
                AudioTrack.PLAYSTATE_PAUSED -> "PAUSED"
                AudioTrack.PLAYSTATE_STOPPED -> "STOPPED"
                else -> "UNKNOWN"
            }
        } ?: "NULL"
    }
    
    private fun handleWriteError(errorCode: Int) {
        when (errorCode) {
            AudioTrack.ERROR_INVALID_OPERATION -> {
                println("AudioTrack not properly initialized")
            }
            AudioTrack.ERROR_BAD_VALUE -> {
                println("Invalid parameters provided")
            }
            AudioTrack.ERROR_DEAD_OBJECT -> {
                println("AudioTrack needs to be recreated")
            }
            AudioTrack.ERROR -> {
                println("Generic operation failure")
            }
        }
    }
}