package ru.urbelyx.staff.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.WorkerApiException

/** Заявку передали другому: исполнитель видит, кому и кто решил, а не «требует сверки» (решение владельца 27.11.2026). */
class RevokedOperationReasonTest {
    @Test fun transferredShowsWhoAndWhoDecided() {
        val failure = WorkerApiException(404, "Заявка передана: исполнитель petrov. Решение: мастер sidorov.", "application_transferred")
        assertTrue(failure.isApplicationTransferred)
        assertEquals(
            "Заявка передана: исполнитель petrov. Решение: мастер sidorov. Ваш отчёт не отправлен и сохранён на телефоне.",
            revokedOperationReason(failure),
        )
    }

    @Test fun refusedStartDoesNotSpeakAboutAReport() = assertEquals(
        "Заявка передана: исполнитель petrov. Начало работы не отмечено.",
        revokedOperationReason(WorkerApiException(404, "Заявка передана: исполнитель petrov.", "task_transferred"), WorkerOfflineRepository.KIND_START),
    )

    @Test fun plainNotFoundKeepsOldText() {
        val failure = WorkerApiException(404, "Заявка недоступна этому аккаунту.", "not_found")
        assertFalse(failure.isApplicationTransferred)
        assertEquals("Заявка недоступна текущему профилю; проверьте назначение", revokedOperationReason(failure))
    }

    @Test fun olderCoreWithoutCodeKeepsOldText() =
        assertEquals("Заявка недоступна текущему профилю; проверьте назначение", revokedOperationReason(WorkerApiException(404, "x")))
}
