package com.dadailer.messenger

import com.dadailer.messenger.model.*
import org.junit.Test

class CallRecordTest {
    @Test fun callStateAndHistory() {
        val call = CallRecord("c", "chat", "a", "b", true, "ringing", 1000L)
        check(call.peer("a") == "b" && call.peer("b") == "a")
        check(call.incoming("b", 2000L) && !call.incoming("a", 2000L))
        check(!call.incoming("b", 61000L) && call.label(61000L) == "Пропущен")
        check(!call.terminal && call.copy(status = "declined").terminal)
        check(!call.copy(status = "accepted").incoming("b", 2000L))
        check(call.copy(status = "ended", connectedAt = 3000, endedAt = 8500).durationSeconds() == 5L)
        check(call.copy(status = "ended").label(2000L) == "Отменён")
    }
}
