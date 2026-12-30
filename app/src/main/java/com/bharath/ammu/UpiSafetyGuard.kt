package com.bharath.ammu

object UpiSafetyGuard {

    private val protectedPackages = setOf(
        "com.phonepe.app",
        "com.google.android.apps.nbu.paisa.user",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.dreamplug.androidapp",
        "in.amazon.mShop.android.shopping",
        "com.mobikwik_new",
        "com.freecharge.android"
    )

    fun isProtectedPaymentApp(packageName: String?): Boolean =
        !packageName.isNullOrBlank() && packageName in protectedPackages
}
