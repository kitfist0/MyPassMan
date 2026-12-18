package my.passman.data

enum class SortOrder {
    BY_NAME,
    BY_TAG,

    /** Logins, then notes, cards... in [RecordType] order; by name within a type. */
    BY_TYPE,
    BY_CREATED,
    BY_MODIFIED,
}
