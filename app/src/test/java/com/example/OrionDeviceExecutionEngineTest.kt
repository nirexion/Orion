package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.orion.engine.CommandAuthorization
import com.example.orion.engine.DeviceCommand
import com.example.orion.engine.DeviceCommandManager
import com.example.orion.engine.ExecutionStatus
import com.example.orion.engine.FileOperationController
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OrionDeviceExecutionEngineTest {

    private lateinit var context: Context
    private lateinit var tempSandbox: File
    private lateinit var manager: DeviceCommandManager

    private fun validAuth(
        scopes: Set<String> = CommandAuthorization.DEFAULT_SCOPES,
        expiresAtMs: Long = System.currentTimeMillis() + 60_000L,
        verified: Boolean = true,
    ) = CommandAuthorization(
        sessionId = "sess_test_01",
        clientName = "Test MCP Client",
        tokenFingerprint = "sha256:abc123",
        allowedScopes = scopes,
        issuedAtMs = System.currentTimeMillis() - 1_000L,
        expiresAtMs = expiresAtMs,
        verifiedSignature = verified,
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempSandbox = Files.createTempDirectory("orion_engine_test").toFile()
        manager = DeviceCommandManager(
            context = context,
            fileController = FileOperationController(context, sandboxRootOverride = tempSandbox),
        )
        manager.clearEmergencyStop()
    }

    @After
    fun tearDown() {
        manager.clearEmergencyStop()
        tempSandbox.deleteRecursively()
    }

    @Test
    fun `rejects unverified authorization`() = runTest {
        val result = manager.execute(
            DeviceCommand(
                tool = "device.get_android_version",
                authorization = validAuth(verified = false),
            )
        )
        assertEquals(ExecutionStatus.DENIED_UNAUTHORIZED, result.status)
        assertEquals("UNAUTHORIZED_COMMAND", result.errorCode)
    }

    @Test
    fun `rejects expired authorization and missing scope`() = runTest {
        val expired = manager.execute(
            DeviceCommand(
                tool = "device.get_model",
                authorization = validAuth(expiresAtMs = System.currentTimeMillis() - 5_000L),
            )
        )
        assertEquals(ExecutionStatus.DENIED_UNAUTHORIZED, expired.status)

        val wrongScope = manager.execute(
            DeviceCommand(
                tool = "file.list",
                authorization = validAuth(scopes = setOf("device:read")),
            )
        )
        assertEquals(ExecutionStatus.DENIED_UNAUTHORIZED, wrongScope.status)
    }

    @Test
    fun `rejects unknown tool`() = runTest {
        val result = manager.execute(
            DeviceCommand(
                tool = "device.format_disk",
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.DENIED_POLICY, result.status)
        assertEquals("UNKNOWN_TOOL", result.errorCode)
    }

    @Test
    fun `enforces T2 user confirmation gate`() = runTest {
        val denied = manager.execute(
            DeviceCommand(
                tool = "file.move",
                arguments = mapOf("source" to "a.txt", "destination" to "b.txt"),
                authorization = validAuth(),
                userConfirmationGranted = false,
            )
        )
        assertEquals(ExecutionStatus.DENIED_USER, denied.status)
        assertEquals("USER_CONFIRMATION_REQUIRED", denied.errorCode)

        val confirmingManager = DeviceCommandManager(
            context = context,
            fileController = FileOperationController(context, sandboxRootOverride = tempSandbox),
            confirmationHandler = { _, _ -> true },
        )
        confirmingManager.execute(
            DeviceCommand(
                tool = "file.create",
                arguments = mapOf("file_name" to "source.txt", "content" to "hello"),
                authorization = validAuth(),
            )
        )
        val moved = confirmingManager.execute(
            DeviceCommand(
                tool = "file.move",
                arguments = mapOf("source" to "source.txt", "destination" to "moved.txt"),
                authorization = validAuth(),
                userConfirmationGranted = false,
            )
        )
        assertEquals(ExecutionStatus.SUCCESS, moved.status)
        assertTrue(File(tempSandbox, "moved.txt").exists())
        assertFalse(File(tempSandbox, "source.txt").exists())
    }

    @Test
    fun `emergency stop blocks execution until cleared`() = runTest {
        manager.emergencyStop("User pressed stop")
        val blocked = manager.execute(
            DeviceCommand(
                tool = "device.get_android_version",
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.EMERGENCY_STOPPED, blocked.status)

        manager.clearEmergencyStop()
        val resumed = manager.execute(
            DeviceCommand(
                tool = "device.get_android_version",
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.SUCCESS, resumed.status)
    }

    @Test
    fun `device info and permissions tools return real maps`() = runTest {
        val version = manager.execute(DeviceCommand(tool = "device.get_android_version", authorization = validAuth()))
        val model = manager.execute(DeviceCommand(tool = "device.get_model", authorization = validAuth()))
        val battery = manager.execute(DeviceCommand(tool = "device.get_battery_status", authorization = validAuth()))
        val network = manager.execute(DeviceCommand(tool = "device.get_network_status", authorization = validAuth()))
        val perms = manager.execute(DeviceCommand(tool = "system.get_permissions", authorization = validAuth()))

        assertTrue(version.isSuccess && version.data.containsKey("sdk_int"))
        assertTrue(model.isSuccess && model.data.containsKey("model"))
        assertTrue(battery.isSuccess && battery.data.containsKey("battery_percent"))
        assertTrue(network.isSuccess && network.data.containsKey("transport"))
        assertTrue(perms.isSuccess && perms.data["broad_storage_permission_requested"] == "false")
    }

    @Test
    fun `file operations work inside sandbox and block path traversal`() = runTest {
        val created = manager.execute(
            DeviceCommand(
                tool = "file.create",
                arguments = mapOf("directory" to "notes", "file_name" to "todo.txt", "content" to "Orion OK"),
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.SUCCESS, created.status)

        val listed = manager.execute(
            DeviceCommand(
                tool = "file.list",
                arguments = mapOf("path" to "notes"),
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.SUCCESS, listed.status)
        assertEquals(1, listed.items.size)

        val read = manager.execute(
            DeviceCommand(
                tool = "file.read",
                arguments = mapOf("path" to "notes/todo.txt"),
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.SUCCESS, read.status)
        assertEquals("Orion OK", read.data["content"])

        val copied = manager.execute(
            DeviceCommand(
                tool = "file.copy",
                arguments = mapOf("source" to "notes/todo.txt", "destination" to "notes/todo_copy.txt"),
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.SUCCESS, copied.status)
        assertTrue(File(tempSandbox, "notes/todo_copy.txt").exists())

        val traversal = manager.execute(
            DeviceCommand(
                tool = "file.read",
                arguments = mapOf("path" to "../../etc/passwd"),
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.DENIED_POLICY, traversal.status)
        assertEquals("PATH_TRAVERSAL_BLOCKED", traversal.errorCode)
    }

    @Test
    fun `blocks non-HTTPS URLs and denylisted apps`() = runTest {
        val httpBlocked = manager.execute(
            DeviceCommand(
                tool = "app.open_intent",
                arguments = mapOf("action" to "open_url", "target" to "http://example.com"),
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.DENIED_POLICY, httpBlocked.status)

        val fileUriBlocked = manager.execute(
            DeviceCommand(
                tool = "app.open_intent",
                arguments = mapOf("action" to "view_url", "target" to "file:///sdcard/secret.txt"),
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.DENIED_POLICY, fileUriBlocked.status)

        val selfLaunchBlocked = manager.execute(
            DeviceCommand(
                tool = "app.launch",
                arguments = mapOf("package" to "com.nirexion.orion"),
                authorization = validAuth(),
            )
        )
        assertEquals(ExecutionStatus.DENIED_POLICY, selfLaunchBlocked.status)
        assertEquals("DENYLISTED_APP", selfLaunchBlocked.errorCode)
    }
}
