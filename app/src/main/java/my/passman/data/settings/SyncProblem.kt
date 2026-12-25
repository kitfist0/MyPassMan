package my.passman.data.settings

/** Why sync keeps failing until the user steps in. Transient errors (network etc.) are not tracked. */
enum class SyncProblem {
    /** The cloud backup doesn't open with the stored passphrase (e.g. it was reset on another device). */
    INVALID_PASSPHRASE,

    /** The stored passphrase can't be unwrapped on this device any more (Keystore key lost, restored install). */
    PASSPHRASE_UNAVAILABLE,

    /** The provider wants the user to sign in or grant access again. */
    AUTH_REQUIRED,

    /** The cloud backup was saved by a newer version of the app: only updating this one helps. */
    APP_UPDATE_REQUIRED,
}
