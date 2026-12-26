package com.lagradost.cloudstream3.syncproviders

/*
 * Eklentiler yüklenebilsin diye en küçük karşılıklar. Hesap eşitleme ÇALIŞMAZ;
 * yalnızca "Failed resolution of SyncRepo" hatasını giderir.
 */
open class AuthAPI {
    open val name: String = "NONE"
    open val idPrefix: String = "NONE"
}

open class SyncAPI : AuthAPI() {
    open var requireLibraryRefresh: Boolean = false
}

open class AuthRepo(open val api: AuthAPI) {
    val name: String get() = api.name
    val idPrefix: String get() = api.idPrefix
}

class SyncRepo(override val api: SyncAPI) : AuthRepo(api) {
    var requireLibraryRefresh: Boolean
        get() = api.requireLibraryRefresh
        set(value) { api.requireLibraryRefresh = value }
}
