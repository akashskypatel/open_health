package md.thomas.openoura.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Cloud-provider recognition for the Export database warning (redesign 51). The
 * authorities are the real SAF ones: Drive's caused the reported "0 byte export",
 * and the local MediaProvider/storage authorities must NOT warn.
 */
class CloudProviderNameTest {

    @Test
    fun `known cloud providers are named`() {
        assertEquals("Google Drive", cloudProviderName("com.google.android.apps.docs.storage"))
        assertEquals("OneDrive", cloudProviderName("com.microsoft.skydrive.content.StorageAccessProvider"))
        assertEquals("Dropbox", cloudProviderName("com.dropbox.android.external.storage"))
    }

    @Test
    fun `on-device locations get no warning`() {
        assertNull(cloudProviderName("com.android.providers.media.documents"))
        assertNull(cloudProviderName("com.android.externalstorage.documents"))
        assertNull(cloudProviderName("com.android.packageinstaller.fileprovider"))
        assertNull(cloudProviderName(null))
    }

    @Test
    fun `matching ignores case`() {
        assertEquals("Google Drive", cloudProviderName("COM.GOOGLE.ANDROID.APPS.DOCS.STORAGE"))
    }
}
