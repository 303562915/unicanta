package io.github.samolego.canta.core.shizuku

import android.os.IBinder
import android.os.Process
import android.os.UserHandle
import io.github.samolego.canta.packages.SystemServices
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

/** [SystemServices] through Shizuku: calls run with Shizuku's shell (or root) identity. */
object ShizukuServices : SystemServices {

    @Volatile
    private var selectedUserId: Int = UserHandle.getIdentifier(Process.myUserHandle())

    override fun selectUser(userId: Int) {
        selectedUserId = userId
    }

    override fun service(name: String): IBinder = wrap(SystemServiceHelper.getSystemService(name))

    override fun wrap(binder: IBinder): IBinder = ShizukuBinderWrapper(binder)

    /**
     * The user (or profile) Canta runs in. Both root and shell may act across
     * users, so this works from secondary users and work profiles too.
     */
    override val userId: Int
        get() = selectedUserId
}
