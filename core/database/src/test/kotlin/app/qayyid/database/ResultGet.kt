package app.qayyid.database

import app.qayyid.domain.Result

/** The value of an Ok result; a test that expects a value fails loudly when it got a refusal instead. */
internal fun <T> Result<T>.get(): T = (this as? Result.Ok)?.value ?: error("expected Ok, got " + this)
