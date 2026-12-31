// operators: boolean-return
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

fun isAdult(age: Int): Boolean = age >= 18
fun canExport(isAdmin: Boolean): Boolean { return isAdmin }
fun isKnown(value: Boolean?): Boolean { return value == true }

@OptIn(ExperimentalContracts::class)
fun isString(value: Any?): Boolean {
    contract { returns(true) implies (value is String) }
    return value is String
}

fun main() {
    println(isAdult(20))
    println(canExport(true))
    println(isKnown(false))
    println(isString("text"))
}
