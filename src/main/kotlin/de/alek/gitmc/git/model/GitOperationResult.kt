package de.alek.gitmc.git.model

sealed class GitOperationResult<out T> {
    data class Success<T>(val value: T) : GitOperationResult<T>()
    data class Failure(val message: String, val cause: Throwable? = null) : GitOperationResult<Nothing>()

    val isSuccess get() = this is Success
    fun getOrNull(): T? = (this as? Success)?.value
    fun errorOrNull(): String? = (this as? Failure)?.message

    inline fun <R> map(transform: (T) -> R): GitOperationResult<R> = when (this) {
        is Success -> Success(transform(value))
        is Failure -> Failure(message, cause)
    }
}
