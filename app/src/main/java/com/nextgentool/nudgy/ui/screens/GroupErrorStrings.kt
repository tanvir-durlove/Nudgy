package com.nextgentool.nudgy.ui.screens

import androidx.annotation.StringRes
import com.nextgentool.nudgy.R
import com.nextgentool.nudgy.data.repository.GroupError

/**
 * i18n PR-2 (§4.5) — the localized string for a [GroupError] code.
 *
 * The repository only ever emits codes, never user-visible text; every
 * group error the user sees goes through here (the NavHost toast and the
 * GroupsScreen inline error lines), so EN and bn both live in the string
 * resources. Add a new [GroupError] here at the same time as the enum —
 * the exhaustive `when` fails compilation otherwise.
 */
@StringRes
fun groupErrorStringRes(error: GroupError): Int = when (error) {
    GroupError.SIGN_IN_CREATE_GROUP -> R.string.group_error_sign_in_create_group
    GroupError.ENTER_GROUP_NAME -> R.string.group_error_enter_group_name
    GroupError.CREATE_GROUP_FAILED -> R.string.group_error_create_group_failed
    GroupError.SIGN_IN_JOIN_GROUP -> R.string.group_error_sign_in_join_group
    GroupError.ENTER_JOIN_CODE -> R.string.group_error_enter_join_code
    GroupError.CODE_NO_MATCH -> R.string.group_error_code_no_match
    GroupError.GROUP_UNAVAILABLE -> R.string.group_error_group_unavailable
    GroupError.JOIN_FAILED -> R.string.group_error_join_failed
    GroupError.SIGN_IN_CHANGE_TASKS -> R.string.group_error_sign_in_change_tasks
    GroupError.GROUP_NOT_FOUND -> R.string.group_error_group_not_found
    GroupError.ONLY_CREATOR_CHANGE_TASKS -> R.string.group_error_only_creator_change_tasks
    GroupError.ENTER_TASK_TITLE -> R.string.group_error_enter_task_title
    GroupError.POST_TASK_FAILED -> R.string.group_error_post_task_failed
    GroupError.ENTER_SCHEDULE_TITLE -> R.string.group_error_enter_schedule_title
    GroupError.POST_SCHEDULE_FAILED -> R.string.group_error_post_schedule_failed
    GroupError.SAVE_TASK_FAILED -> R.string.group_error_save_task_failed
    GroupError.DELETE_ITEM_FAILED -> R.string.group_error_delete_item_failed
    GroupError.SIGN_IN_UPDATE_TASK -> R.string.group_error_sign_in_update_task
    GroupError.TASK_UNAVAILABLE -> R.string.group_error_task_unavailable
    GroupError.TASK_NOT_IN_GROUP -> R.string.group_error_task_not_in_group
    GroupError.UPDATE_TASK_FAILED -> R.string.group_error_update_task_failed
    GroupError.SIGN_IN_SEND_NOTICE -> R.string.group_error_sign_in_send_notice
    GroupError.WRITE_NOTICE_FIRST -> R.string.group_error_write_notice_first
    GroupError.NOTICE_TOO_LONG -> R.string.group_error_notice_too_long
    GroupError.ONLY_CREATOR_SEND_NOTICE -> R.string.group_error_only_creator_send_notice
    GroupError.SEND_NOTICE_FAILED -> R.string.group_error_send_notice_failed
    GroupError.MEMBER_NOT_IN_GROUP -> R.string.group_error_member_not_in_group
    GroupError.ASSIGN_TASK_FAILED -> R.string.group_error_assign_task_failed
    GroupError.SIGN_IN_LEAVE_GROUP -> R.string.group_error_sign_in_leave_group
    GroupError.CREATOR_CANNOT_LEAVE -> R.string.group_error_creator_cannot_leave
    GroupError.LEAVE_GROUP_FAILED -> R.string.group_error_leave_group_failed
    GroupError.SIGN_IN_DELETE_GROUP -> R.string.group_error_sign_in_delete_group
    GroupError.ONLY_CREATOR_DELETE_GROUP -> R.string.group_error_only_creator_delete_group
    GroupError.DELETE_GROUP_FAILED -> R.string.group_error_delete_group_failed
    GroupError.SIGN_IN_USE_LISTS -> R.string.group_error_sign_in_use_lists
    GroupError.LIST_NOT_FOUND -> R.string.group_error_list_not_found
    GroupError.LIST_NOT_IN_GROUP -> R.string.group_error_list_not_in_group
    GroupError.ENTER_LIST_NAME -> R.string.group_error_enter_list_name
    GroupError.CREATE_LIST_FAILED -> R.string.group_error_create_list_failed
    GroupError.RENAME_LIST_NOT_ALLOWED -> R.string.group_error_rename_list_not_allowed
    GroupError.RENAME_LIST_FAILED -> R.string.group_error_rename_list_failed
    GroupError.DELETE_LIST_NOT_ALLOWED -> R.string.group_error_delete_list_not_allowed
    GroupError.DELETE_LIST_FAILED -> R.string.group_error_delete_list_failed
    GroupError.ENTER_ITEM_NAME -> R.string.group_error_enter_item_name
    GroupError.ITEM_NOT_FOUND -> R.string.group_error_item_not_found
    GroupError.ITEM_NOT_IN_LIST -> R.string.group_error_item_not_in_list
    GroupError.ADD_ITEM_FAILED -> R.string.group_error_add_item_failed
    GroupError.UPDATE_ITEM_FAILED -> R.string.group_error_update_item_failed
    GroupError.DELETE_ITEM_NOT_ALLOWED -> R.string.group_error_delete_item_not_allowed
    GroupError.ENTER_COMMENT -> R.string.group_error_enter_comment
    GroupError.COMMENT_NOT_FOUND -> R.string.group_error_comment_not_found
    GroupError.COMMENT_NOT_IN_ITEM -> R.string.group_error_comment_not_in_item
    GroupError.SEND_COMMENT_FAILED -> R.string.group_error_send_comment_failed
    GroupError.DELETE_COMMENT_FAILED -> R.string.group_error_delete_comment_failed
    GroupError.DELETE_COMMENT_NOT_ALLOWED -> R.string.group_error_delete_comment_not_allowed
    GroupError.ASSIGN_ITEM_FAILED -> R.string.group_error_assign_item_failed
}
