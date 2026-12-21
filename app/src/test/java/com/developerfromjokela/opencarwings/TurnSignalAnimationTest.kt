package com.developerfromjokela.opencarwings

import com.developerfromjokela.opencarwings.ui.elements.TurnSignalPattern
import com.developerfromjokela.opencarwings.ui.elements.resolveTurnSignalPatternForAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TurnSignalAnimationTest {

    @Test
    fun doorUnlockAlertTriggersSingleFlash() {
        val pattern = resolveTurnSignalPatternForAlert(12)
        assertEquals(TurnSignalPattern.UNLOCK, pattern)
        assertEquals(1, pattern?.flashCount)
    }

    @Test
    fun doorLockAlertTriggersDoubleFlash() {
        val pattern = resolveTurnSignalPatternForAlert(13)
        assertEquals(TurnSignalPattern.LOCK, pattern)
        assertEquals(2, pattern?.flashCount)
    }

    @Test
    fun unrelatedAndErrorAlertsDoNotTriggerTurnSignals() {
        listOf(1, 2, 14, 95, 99).forEach { alertType ->
            assertNull("Alert type $alertType should not trigger turn signals", resolveTurnSignalPatternForAlert(alertType))
        }
    }
}
