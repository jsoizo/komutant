package sample.limits

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class LimitsTest : FunSpec({
    context("carry-on limits") {
        test("rejectsOverweightCarryOn") {
            canCarryOn(10) shouldBe false
        }
    }

    test("allowsQuickTransfer") {
        isQuickTransfer(15) shouldBe true
    }
})
