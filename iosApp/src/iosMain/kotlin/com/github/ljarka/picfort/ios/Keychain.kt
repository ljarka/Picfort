package com.github.ljarka.picfort.ios

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

private const val SERVICE = "com.github.ljarka.picfort"

/** The app's secrets in the iPhone's Keychain. They stay on this iPhone: never in iCloud or on another phone. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal object Keychain {

    fun read(name: String): String? = memScoped {
        val query = item(name)
        CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
        val found = alloc<CFTypeRefVar>()
        val status = SecItemCopyMatching(query, found.ptr)
        CFRelease(query)
        if (status != errSecSuccess) return null
        val data = CFBridgingRelease(found.value) as? NSData ?: return null
        NSString.create(data, NSUTF8StringEncoding)?.toString()
    }

    /** Replaces the old value. False when the Keychain refused. */
    fun write(name: String, value: String): Boolean {
        delete(name)
        val item = item(name)
        item.addObject(kSecValueData, NSString.create(string = value).dataUsingEncoding(NSUTF8StringEncoding))
        CFDictionaryAddValue(item, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
        val status = SecItemAdd(item, null)
        CFRelease(item)
        return status == errSecSuccess
    }

    fun delete(name: String) {
        val query = item(name)
        SecItemDelete(query)
        CFRelease(query)
    }

    /** What names one item; the caller releases it. */
    private fun item(name: String): CFMutableDictionaryRef? {
        val item = CFDictionaryCreateMutable(
            null,
            0,
            kCFTypeDictionaryKeyCallBacks.ptr,
            kCFTypeDictionaryValueCallBacks.ptr,
        )
        CFDictionaryAddValue(item, kSecClass, kSecClassGenericPassword)
        item.addObject(kSecAttrService, SERVICE)
        item.addObject(kSecAttrAccount, name)
        return item
    }

    /** The dictionary keeps its own reference; ours is released here. */
    private fun CFMutableDictionaryRef?.addObject(key: CFStringRef?, value: Any?) {
        val reference: CFTypeRef? = CFBridgingRetain(value)
        CFDictionaryAddValue(this, key, reference)
        CFRelease(reference)
    }
}
