package sample.limits

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LimitsTest :
    FunSpec({
        context("carry-on limits") {
            test("rejectsOverweightCarryOn") {
                canCarryOn(10) shouldBe false
            }
        }
    })

class TransferSpec :
    FunSpec({
        test("allowsQuickTransfer") {
            isQuickTransfer(15) shouldBe true
            withContext(Dispatchers.Default) { isQuickTransfer(15) shouldBe true }
        }
    })
