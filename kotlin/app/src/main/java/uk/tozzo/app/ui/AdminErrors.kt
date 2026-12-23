package uk.tozzo.app.ui

import uk.tozzo.app.R
import uk.tozzo.app.core.network.toApiProblem
import java.io.IOException

/** The message of a failed management call, by its `code`; [fallback] says what was being done. */
fun Throwable.adminMessage(fallback: Int): Int {
    val problem = toApiProblem()
    return when (problem?.code) {
        "USER_EMAIL_EXISTS" -> R.string.emp_email_in_use
        "PASSWORD_INVALID" -> R.string.emp_weak_password
        "EMPLOYEE_LIMIT_REACHED", "MANAGER_LIMIT_REACHED" -> R.string.emp_limit
        "PLAN_UPGRADE_REQUIRED" -> R.string.rep_plan_required
        null -> if (this is IOException) R.string.admin_offline else fallback
        else -> fallback
    }
}
