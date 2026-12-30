package sample

fun isFreezing(temperature: Int): Boolean = temperature < 0

fun needsRestock(quantity: Int): Boolean = quantity < 10

fun canRetry(attempts: Int): Boolean = attempts < 3

fun waitForNonNegative(remaining: Int) {
    while (remaining < 0) {
    }
}
