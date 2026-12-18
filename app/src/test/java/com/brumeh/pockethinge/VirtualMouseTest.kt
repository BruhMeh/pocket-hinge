package com.brumeh.pockethinge

import com.brumeh.pockethinge.input.Steps
import com.brumeh.pockethinge.input.UinputJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class VirtualMouseTest {
    private fun obj(line: String) = Json.parseToJsonElement(line).jsonObject
    private fun events(line: String) = obj(line)["events"] as JsonArray

    @Test
    fun registerDeclaresButtonsAndAxesAsNumbers() {
        val conf = obj(UinputJson.REGISTER)["configuration"]!!.jsonArray
        assertEquals("[1,2]", conf[0].jsonObject["data"].toString())
        assertEquals("[272,273]", conf[1].jsonObject["data"].toString())
        assertEquals("[0,1,8]", conf[2].jsonObject["data"].toString())
    }

    @Test
    fun linesEndWithASyncReport() {
        assertEquals("[2,0,5,2,1,-3,0,0,0]", events(UinputJson.move(5, -3)).toString())
        assertEquals("[1,272,1,0,0,0]", events(UinputJson.button(UinputJson.BTN_LEFT, true)).toString())
        assertEquals("[2,8,-2,0,0,0]", events(UinputJson.wheel(-2)).toString())
        assertEquals("50", obj(UinputJson.delay(50))["duration"].toString())
    }

    @Test
    fun stepsKeepTheRestSoSlowFingersStillMove() {
        val s = Steps()
        assertEquals(listOf(0, 1, 0, 1), listOf(0.6f, 0.6f, 0.6f, 0.6f).map(s::take))
        val w = Steps(40f)
        assertEquals(listOf(0, 1, -1), listOf(30f, 20f, -60f).map(w::take))
    }
}
