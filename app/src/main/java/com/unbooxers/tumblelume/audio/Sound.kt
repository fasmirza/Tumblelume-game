package com.unbooxers.tumblelume.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import com.unbooxers.tumblelume.R

/** Short effects through SoundPool, looping music through MediaPlayer. All audio is synthesised by tools/audio/synth.py. */
class Sound(private val context: Context) {
    var soundOn = true
    var musicOn = true
        set(v) { field = v; refresh() }
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val pool = SoundPool.Builder().setMaxStreams(8).setAudioAttributes(attrs).build()
    private val ids = mapOf(
        "tap" to R.raw.tap, "swap" to R.raw.swap, "bad" to R.raw.bad, "land" to R.raw.land, "make" to R.raw.make, "line" to R.raw.line,
        "burst" to R.raw.burst, "prism" to R.raw.prism, "fly" to R.raw.fly, "crate" to R.raw.crate, "frost" to R.raw.frost,
        "lantern" to R.raw.lantern, "gloom" to R.raw.gloom, "shuffle" to R.raw.shuffle, "coin" to R.raw.coin, "star" to R.raw.star,
        "win" to R.raw.win, "lose" to R.raw.lose, "whoosh" to R.raw.whoosh, "match1" to R.raw.match1, "match2" to R.raw.match2,
        "match3" to R.raw.match3, "match4" to R.raw.match4, "match5" to R.raw.match5, "match6" to R.raw.match6,
    ).mapValues { pool.load(context, it.value, 1) }
    private val lastPlayed = HashMap<String, Long>()
    private var player: MediaPlayer? = null
    private var playing = 0
    private var wanted = 0
    private var foreground = false

    fun play(name: String, volume: Float = 1f, rate: Float = 1f) {
        if (!soundOn || !foreground) return
        val now = System.nanoTime() / 1_000_000
        if (now - (lastPlayed[name] ?: 0) < 45) return // stops a big clear from stacking one sound into a roar
        lastPlayed[name] = now
        ids[name]?.let { pool.play(it, volume, volume, 1, 0, rate) }
    }

    fun music(inLevel: Boolean) { wanted = if (inLevel) R.raw.music_play else R.raw.music_home; refresh() }
    fun onStart() { foreground = true; refresh() }
    fun onStop() { foreground = false; refresh() }

    private fun refresh() {
        // Leave the player's own music or podcast alone.
        val othersPlaying = player?.isPlaying != true &&
            (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).isMusicActive
        if (!musicOn || !foreground || wanted == 0 || othersPlaying) { if (player?.isPlaying == true) player?.pause(); return }
        if (playing != wanted) {
            player?.release()
            player = MediaPlayer.create(context, wanted, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(), 0)
                ?.apply { isLooping = true; setVolume(.4f, .4f) }
            playing = wanted
        }
        player?.start()
    }

    fun release() { pool.release(); player?.release(); player = null }
}
