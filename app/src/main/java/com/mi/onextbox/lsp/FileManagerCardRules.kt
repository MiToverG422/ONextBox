package com.mi.onextbox.lsp

internal object FileManagerCardRules {
    const val PACKAGE_NAME = "com.coloros.filemanager"

    fun shouldHide(hideRequested: Boolean, packageName: String): Boolean =
        hideRequested && packageName == PACKAGE_NAME

    fun isDisplayPredicate(name: String, returnType: String, parameterTypes: List<String>): Boolean =
        name == "l" && returnType == "boolean" && parameterTypes == listOf(
            "androidx.fragment.app.FragmentActivity", "boolean",
        )

    fun inlineBinder(static: Boolean, parameters: List<String>, callbackInterface: Boolean, result: String) =
        static && parameters.size == 3 && parameters[0] == "android.view.ViewGroup" &&
            parameters[1] == "androidx.fragment.app.FragmentActivity" &&
            callbackInterface && result == "java.lang.Object"

    fun isCardFactory(name: String, returnType: String, parameterTypes: List<String>): Boolean =
        name == "c" && returnType == "jn.d" && parameterTypes == listOf(
            "android.view.ViewGroup", "androidx.fragment.app.FragmentActivity", "boolean", "bz.l",
        )
}
