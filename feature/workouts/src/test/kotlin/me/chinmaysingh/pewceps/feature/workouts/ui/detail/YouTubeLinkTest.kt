package me.chinmaysingh.pewceps.feature.workouts.ui.detail

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class YouTubeLinkTest {
    private val id = "wm47Swzn_98"

    @Test
    fun `watch links`() {
        assertEquals(id, parseYouTubeVideoId("https://www.youtube.com/watch?v=$id"))
        assertEquals(id, parseYouTubeVideoId("https://m.youtube.com/watch?v=$id"))
        assertEquals(id, parseYouTubeVideoId("youtube.com/watch?v=$id"))
        assertEquals(id, parseYouTubeVideoId("https://www.youtube.com/watch?feature=share&v=$id&t=82s"))
        assertEquals(id, parseYouTubeVideoId("https://www.youtube.com/watch?v=$id#t=10"))
    }

    @Test
    fun `short, shorts, embed and live links`() {
        assertEquals(id, parseYouTubeVideoId("https://youtu.be/$id"))
        assertEquals(id, parseYouTubeVideoId("https://youtu.be/$id?t=5"))
        assertEquals(id, parseYouTubeVideoId("https://www.youtube.com/shorts/$id"))
        assertEquals(id, parseYouTubeVideoId("https://www.youtube.com/embed/$id?rel=0"))
        assertEquals(id, parseYouTubeVideoId("https://www.youtube-nocookie.com/embed/$id"))
        assertEquals(id, parseYouTubeVideoId("https://www.youtube.com/live/$id"))
        assertEquals(id, parseYouTubeVideoId("  https://youtu.be/$id  "))
    }

    @Test
    fun `not a video link gives null`() {
        assertNull(parseYouTubeVideoId(null))
        assertNull(parseYouTubeVideoId(""))
        assertNull(parseYouTubeVideoId("https://vimeo.com/123456789"))
        assertNull(parseYouTubeVideoId("https://www.youtube.com/"))
        assertNull(parseYouTubeVideoId("https://www.youtube.com/watch"))
        assertNull(parseYouTubeVideoId("https://www.youtube.com/watch?v=short"))
        assertNull(parseYouTubeVideoId("https://www.youtube.com/@channel"))
        assertNull(parseYouTubeVideoId("https://notyoutube.com/watch?v=$id"))
        assertNull(parseYouTubeVideoId("https://evil.com/?u=youtube.com/watch?v=$id"))
    }

    @Test
    fun `embed url uses the no-cookie host`() {
        assertEquals("https://www.youtube-nocookie.com/embed/$id", youTubeEmbedUrl(id))
    }
}
