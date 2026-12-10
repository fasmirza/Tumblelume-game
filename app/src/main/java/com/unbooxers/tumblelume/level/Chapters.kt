package com.unbooxers.tumblelume.level

import android.content.Context
import com.unbooxers.tumblelume.engine.*

class Chapter(
    val index: Int, val title: String, val story: String, val done: String, val tasks: List<String>,
    /** ground, ground shade, path, accent, accent dark, sky */
    val ground: Long, val shade: Long, val path: Long, val accent: Long, val accentDark: Long, val sky: Long,
)

val CHAPTERS = listOf(
    Chapter(0, "Mosslight Meadow", "Last night every light in the valley tumbled out of the sky. Pim, a very small lumling, has decided to put them all back. The meadow is as good a place to begin as any.",
        "The meadow hums again, and someone has left a kettle on.", listOf("Light the lamppost", "Mend the old well", "Rebuild Clover Cottage", "Wake the apple tree", "Turn the windmill"),
        0xFF8FD94F, 0xFF6BC247, 0xFFF9E7B4, 0xFF2FA866, 0xFF17794A, 0xFF8ED6FF),
    Chapter(1, "Honeycomb Harbor", "The harbor bees steer by lantern light, and tonight they keep delivering honey to the wrong boats. Pim rolls up two very short sleeves.",
        "Every boat has exactly the right amount of honey. Nearly.", listOf("Settle the great hive", "Open the fruit stall", "Launch the Amberwing", "Fill the plaza fountain", "Relight the lighthouse"),
        0xFFF4D98E, 0xFFE4BE6A, 0xFFFFF6DE, 0xFF1BA3C6, 0xFF0E7492, 0xFFFFE0A3),
    Chapter(2, "Mushroom Market", "Mags the moth-owl runs the market, and she has lost her spectacles in the dark. They are on her face. Pim is too polite to say so.",
        "Mags has found her spectacles. She says she knew all along.", listOf("Raise the red toadstool", "Set up Mags's stall", "Hang the market lamp", "Tile the violet cottage", "Raise the spotted inn"),
        0xFF6FBF72, 0xFF4FA46C, 0xFFF5D0A8, 0xFFB44FD6, 0xFF7E2EA0, 0xFFE0A9E8),
    Chapter(3, "Frostpetal Falls", "Up here the waterfalls froze in mid-splash, and a light is stuck in every icicle. Pim's ears are cold. Onward.",
        "The falls are falling. The snow person has asked for a smaller hat.", listOf("Trim the tall pine", "Cheer up the snow person", "Uncover the crystals", "Warm the blue cottage", "Thaw the fountain"),
        0xFFDCEEFF, 0xFFB7D9F8, 0xFF8FC0EC, 0xFF4C86E0, 0xFF2C5AB0, 0xFFBFE0FF),
    Chapter(4, "Cloudspinner Peaks", "The cloudspinners weave each morning's sky by lamplight. Without it they have been knitting fog, and the fog has sleeves.",
        "Tomorrow's sky is finished early, with a pocket.", listOf("Bloom the blossom tree", "Patch the balloon", "Dress the sky arch", "Spin the cloud mill", "Polish the peak beacon"),
        0xFFE9D6FF, 0xFFCFB2F6, 0xFFFFE6BA, 0xFFE667A8, 0xFFB03D7C, 0xFFD6CCFF),
    Chapter(5, "Emberglow Dunes", "A caravan has been going in circles since sunset. It is a very nice circle, but they would quite like to stop.",
        "The caravan is home. They have kept the circle, for walks.", listOf("Water the old cactus", "Pitch the great tent", "Dig the oasis well", "Kindle the ember lamp", "Polish the sunstones"),
        0xFFF3B869, 0xFFE39C50, 0xFFFFE6B4, 0xFFE4573D, 0xFFA93427, 0xFFFFB27A),
    Chapter(6, "Starwhistle Observatory", "One light is left to place, and it belongs at the very top. Pim looks up. Then further up. Then packs a sandwich.",
        "The sky is full again. Pim can finally see in the dark, and it was worth every step.", listOf("Light the star lamp", "Tune the singing crystals", "Open the comet arch", "Wind the night tower", "Aim the great telescope"),
        0xFF5058B4, 0xFF3D439A, 0xFFA79CF0, 0xFFF0A92E, 0xFFB8740E, 0xFF39408F),
)

class LevelRepository(private val context: Context) {
    private val cache = arrayOfNulls<List<LevelDef>>(7)
    @Synchronized fun chapter(ch: Int): List<LevelDef> = cache[ch] ?: LevelCodec.parseChapter(
        context.assets.open("levels/chapter_${ch + 1}.json").bufferedReader().use { it.readText() }).also { cache[ch] = it }
    fun get(id: Int): LevelDef = chapter((id - 1) / 100)[(id - 1) % 100]
}

/** A short lesson shown on the first level that needs it. [gift] puts that special on the board to try. */
class Lesson(val title: String, val text: String, val gift: Special? = null, val art: String)

val LESSONS: Map<Int, Lesson> = mapOf(
    1 to Lesson("Make a match", "Swipe a piece onto its neighbour to line up three of a kind. Your goal is at the top.", null, "p_berry"),
    3 to Lesson("Four in a row", "Match four in a line to make a Breeze that sweeps a whole row or column. Here is one: tap it twice to set it off.", Special.ROW, "ov_line"),
    5 to Lesson("Make a square", "Match a 2 by 2 square to make a Firefly. It flies straight to something you need. Tap this one twice.", Special.FLY, "ov_wings"),
    7 to Lesson("Corners go boom", "Match an L or T shape to make a Bloomburst that clears the area around it. Try this one.", Special.BURST, "ov_burst"),
    9 to Lesson("Five in a row", "Match five in a line to make a Prism Orb. Swap it with any piece to clear every piece like it.", Special.PRISM, "p_prism"),
    12 to Lesson("Better together", "Swap two special pieces with each other for a much bigger effect.", Special.ROW, "p_prism"),
    16 to Lesson("Frost", "Clear a piece sitting on frost to melt it. Melt every patch.", null, "p_drop"),
    41 to Lesson("Crates", "Match right beside a crate to break it. Special pieces can hit crates directly.", null, "b_crate"),
    101 to Lesson("Brambles", "Pieces in brambles cannot move. Match them where they stand to set them free.", null, "b_bramble"),
    141 to Lesson("Strapped crates", "A crate with iron straps takes two hits.", null, "b_crate2"),
    201 to Lesson("Lanterns", "Clear the pieces beneath a lantern so it drops to the glowing arrows at the bottom.", null, "b_lantern"),
    301 to Lesson("Thick frost", "Brighter, cracked frost is two layers deep. Clear it twice.", null, "p_drop"),
    401 to Lesson("Gloom", "Match beside gloom to clear it. Any move that leaves it alone lets it creep into one more space.", null, "b_gloom"),
    501 to Lesson("Colour pots", "A pot only opens for a match of the piece painted on it, or for a special piece.", null, "b_pot"),
)
