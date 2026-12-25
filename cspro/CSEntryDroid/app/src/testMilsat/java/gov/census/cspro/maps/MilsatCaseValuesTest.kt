package gov.census.cspro.maps

import africa.milsat.loci.core.arcgis.ArcGisFormType
import africa.milsat.loci.core.arcgis.ArcGisValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MilsatCaseValuesTest {
    private fun item(name: String, type: String, length: Int, decimals: Int? = null, max: Int = 1) =
        """{"name":"$name","occurrences":{"maximum":$max},"contentType":"$type","length":$length${decimals?.let { ""","decimals":$it""" } ?: ""}}"""

    private val dictionary = """{"type":"json","value":{"name":"STRUCTURES_DICT","levels":[{"name":"L",
        "ids":{"items":[${item("ST_NUMBER", "numeric", 3, 0)}]},
        "records":[{"name":"REC","occurrences":{"maximum":1},"items":[
            ${item("ST_TYPE", "numeric", 1, 0)},${item("ST_LATITUDE", "numeric", 10, 6)},${item("ST_NAME", "alpha", 50)},
            ${item("ST_MANY", "alpha", 5, null, 3)},${item("ST_DATE", "date", 8)}]},
          {"name":"REPEAT","occurrences":{"maximum":9},"items":[${item("MEMBER", "alpha", 5)}]}]}]}}"""

    private val case = """{"type":"json","value":{"key":"002","L":{"ST_NUMBER":{"code":2},"REC":[
        {"ST_TYPE":{"code":1},"ST_LATITUDE":{"code":6.5935},"ST_NAME":{"code":"Adeola"},"ST_MANY":{}}]}}}"""

    @Test fun readsTheDictionaryNameAndSingleAnswerItems() {
        assertEquals("STRUCTURES_DICT", MilsatCaseValues.dictionaryName(dictionary))
        val items = MilsatCaseValues.items(dictionary)
        assertEquals(listOf("ST_NUMBER", "ST_TYPE", "ST_LATITUDE", "ST_NAME"), items.map { it.name })
        assertEquals(MilsatCaseValues.Kind.WHOLE, items[1].kind)
        assertEquals(MilsatCaseValues.Kind.DECIMAL, items[2].kind)
        assertEquals(MilsatCaseValues.Kind.TEXT, items[3].kind)
        assertEquals(50, items[3].length)
    }

    @Test fun unreadableTextGivesNothing() {
        for (text in listOf(null, "", "nope", "{}")) {
            assertTrue(MilsatCaseValues.items(text).isEmpty())
            assertNull(MilsatCaseValues.dictionaryName(text))
        }
    }

    @Test fun formFieldsCarryTheKindAndLengthAndRenames() {
        val fields = MilsatCaseValues.formFields(MilsatCaseValues.items(dictionary), mapOf("st_name" to "OWNER"))
        assertEquals(listOf("ST_NUMBER", "ST_TYPE", "ST_LATITUDE", "OWNER"), fields.map { it.name })
        assertEquals(listOf(ArcGisFormType.WHOLE, ArcGisFormType.WHOLE, ArcGisFormType.DECIMAL, ArcGisFormType.TEXT), fields.map { it.type })
        assertEquals(50, fields.last().length)
    }

    @Test fun answersAreTypedByTheDictionaryNotByTheirJsonShape() {
        val values = MilsatCaseValues.values(MilsatCaseValues.items(dictionary), case)
        assertEquals(ArcGisValue.Whole(2), values["ST_NUMBER"])
        assertEquals(ArcGisValue.Whole(1), values["ST_TYPE"])
        assertEquals(ArcGisValue.Decimal(6.5935), values["ST_LATITUDE"])
        assertEquals(ArcGisValue.Text("Adeola"), values["ST_NAME"])
        assertEquals(4, values.size)
    }

    @Test fun aRenameMovesTheAnswerToTheColumn() {
        val values = MilsatCaseValues.values(MilsatCaseValues.items(dictionary), case, mapOf("ST_NAME" to "OWNER"))
        assertEquals(ArcGisValue.Text("Adeola"), values["OWNER"])
        assertNull(values["ST_NAME"])
    }

    @Test fun aWholeItemWithAFractionIsKeptAsDecimalSoTheCheckCanRefuseIt() {
        val odd = """{"value":{"L":{"ST_TYPE":{"code":2.5}}}}"""
        assertEquals(ArcGisValue.Decimal(2.5), MilsatCaseValues.values(MilsatCaseValues.items(dictionary), odd)["ST_TYPE"])
    }

    @Test fun blankAndNotAppliedAnswersAreLeftOut() {
        val blank = """{"value":{"L":{"ST_NAME":{"code":"  "},"ST_TYPE":{},"ST_LATITUDE":{"code":null}}}}"""
        assertTrue(MilsatCaseValues.values(MilsatCaseValues.items(dictionary), blank).isEmpty())
        assertTrue(MilsatCaseValues.values(MilsatCaseValues.items(dictionary), null).isEmpty())
    }

    @Test fun anErrorAnswerIsNotReadable() {
        val error = """{"type":"exception","value":{"name":"SomeError","message":"nope"}}"""
        assertTrue(!MilsatCaseValues.readable(error))
        assertNull(MilsatCaseValues.dictionaryName(error))
        assertTrue(MilsatCaseValues.items(error).isEmpty())
        assertTrue(MilsatCaseValues.values(MilsatCaseValues.items(dictionary), error).isEmpty())
        assertTrue(MilsatCaseValues.readable(case))
        assertTrue(!MilsatCaseValues.readable(null))
    }

    @Test fun onlyTheFirstLevelIsRead() {
        val deeper = """{"type":"json","value":{"name":"D","levels":[
            {"name":"L1","ids":{"items":[${item("A", "alpha", 3)}]},"records":[]},
            {"name":"L2","ids":{"items":[${item("B", "alpha", 3)}]},"records":[]}]}}"""
        assertEquals(listOf("A"), MilsatCaseValues.items(deeper).map { it.name })
    }

    @Test fun aRenameOntoAnotherItemsNameWinsAndLeavesOneColumn() {
        val items = MilsatCaseValues.items(dictionary)
        val columns = mapOf("ST_TYPE" to "st_name")
        val fields = MilsatCaseValues.formFields(items, columns)
        assertEquals(1, fields.count { it.name.equals("ST_NAME", ignoreCase = true) })
        assertEquals("st_name", fields.first { it.name.equals("ST_NAME", ignoreCase = true) }.name)
        val values = MilsatCaseValues.values(items, case, columns)
        assertEquals(ArcGisValue.Whole(1), values["st_name"])
        assertEquals(1, values.keys.count { it.equals("ST_NAME", ignoreCase = true) })
    }

    @Test fun aShadowedItemNeverFillsARenamedColumn() {
        val items = MilsatCaseValues.items(dictionary)
        val blankType = """{"type":"json","value":{"key":"2","L":{"REC":[{"ST_TYPE":{},"ST_NAME":{"code":"Adeola"}}]}}}"""
        val values = MilsatCaseValues.values(items, blankType, mapOf("ST_TYPE" to "ST_NAME"))
        assertTrue(values.isEmpty())
    }

    @Test fun anAnswerDeeperThanARecordOfTheFirstLevelIsNotRead() {
        val items = MilsatCaseValues.items(dictionary)
        val deeper = """{"type":"json","value":{"key":"2","ST_NAME":{"code":"top"},"L":{"L2":[{"REC2":[{"ST_NAME":{"code":"deep"}}]}],"REC":[{"ST_TYPE":{"code":1}}]}}}"""
        assertEquals(mapOf("ST_TYPE" to ArcGisValue.Whole(1)), MilsatCaseValues.values(items, deeper))
    }
}
