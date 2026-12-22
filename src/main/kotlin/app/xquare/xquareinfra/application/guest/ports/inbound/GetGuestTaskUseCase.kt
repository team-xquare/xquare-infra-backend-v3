package app.xquare.xquareinfra.application.guest.ports.inbound

import app.xquare.xquareinfra.domain.guest.GuestTaskState
import app.xquare.xquareinfra.domain.user.User

data class GetGuestTaskQuery(
    val user: User,
    val vmid: Int,
    val taskId: String,
)

data class GetGuestTaskResult(
    val state: GuestTaskState,
)

interface GetGuestTaskUseCase {
    fun getTask(query: GetGuestTaskQuery): GetGuestTaskResult
}
