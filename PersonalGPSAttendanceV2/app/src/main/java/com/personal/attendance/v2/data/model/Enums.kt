package com.personal.attendance.v2.data.model

enum class SessionState {
    NOT_STARTED,
    ACTIVE,
    TEMPORARILY_OUT,
    COMPLETED;

    companion object {
        fun fromString(value: String?): SessionState {
            return entries.firstOrNull { it.name == value } ?: NOT_STARTED
        }
    }
}

enum class GpsEventType {
    ENTER,
    EXIT,
    MANUAL_IN,
    MANUAL_OUT;

    companion object {
        fun fromString(value: String?): GpsEventType {
            return entries.firstOrNull { it.name == value } ?: ENTER
        }
    }
}

enum class EventSource {
    GEOFENCE,
    MANUAL,
    SYSTEM,
    TEST;

    companion object {
        fun fromString(value: String?): EventSource {
            return entries.firstOrNull { it.name == value } ?: GEOFENCE
        }
    }
}

enum class ProcessingStatus {
    CHECK_IN,
    PENDING_EXIT,
    CONTINUED_SESSION,
    CHECK_OUT,
    REOPENED_SESSION,
    IGNORED_DUPLICATE,
    IGNORED_OUT_OF_ORDER,
    IGNORED_MANUAL_CLOSED,
    IGNORED_NO_ACTIVE_SESSION,
    ERROR;

    companion object {
        fun fromString(value: String?): ProcessingStatus {
            return entries.firstOrNull { it.name == value } ?: ERROR
        }
    }
}

enum class CorrectionAction {
    MANUAL_CHECK_IN,
    MANUAL_CHECK_OUT,
    EDIT,
    ADD,
    DELETE;

    companion object {
        fun fromString(value: String?): CorrectionAction {
            return entries.firstOrNull { it.name == value } ?: EDIT
        }
    }
}
