package com.neutrino.slides.core

import com.neutrino.slides.core.deck.SlideFrame
import com.neutrino.slides.core.editor.SlideGeometry
import org.junit.Test
import org.junit.Assert.assertEquals

class SlideGeometryTest {
    @Test fun `scaling keeps the middle and stays on the slide`() {
        val larger = SlideGeometry.scale(SlideFrame(40.0, 40.0, 20.0, 10.0), 1.5)
        assertEquals(SlideFrame(35.0, 37.5, 30.0, 15.0), larger)
        assertEquals(0.0, SlideGeometry.scale(SlideFrame(0.0, 0.0, 20.0, 10.0), 1.5).x, 1e-9)
        assertEquals(100.0, SlideGeometry.scale(SlideFrame(10.0, 0.0, 90.0, 90.0), 1.5).w, 1e-9)
    }
}
