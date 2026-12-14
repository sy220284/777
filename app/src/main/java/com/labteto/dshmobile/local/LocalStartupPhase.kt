package com.labteto.dshmobile.local

/** The process boundary before the normal, independently observable session-loading UI. */
enum class LocalStartupPhase {
    PENDING, OPENING_STORAGE, BINDING, READY, STORAGE_FAILED, BINDING_FAILED,
}
