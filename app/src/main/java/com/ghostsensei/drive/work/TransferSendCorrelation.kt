package com.ghostsensei.drive.work

/** Telegram temporary ids are scoped to a chat on the captured client. */
object TransferSendCorrelation {
    fun matches(expectedChat: Long, expectedTemporaryId: Long, actualChat: Long, actualTemporaryId: Long): Boolean =
        expectedTemporaryId != 0L && expectedChat == actualChat && expectedTemporaryId == actualTemporaryId
}
