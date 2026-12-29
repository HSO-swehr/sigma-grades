package sigma.deploy

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.yaml.snakeyaml.Yaml
import java.nio.file.Path
import kotlin.io.path.readText

/** What a manipulated image must not reach. */
class ComposeTest {
    private val compose: Map<String, Map<String, Map<String, Any?>?>> =
        Yaml().load(Path.of("deploy/compose.yaml").readText().replace("name: sigma\n", ""))
    private val services = compose.getValue("services").mapValues { it.value!! }

    private fun networks(service: String) = services.getValue(service)["networks"] as List<*>

    @ParameterizedTest
    @ValueSource(strings = ["app", "wartung"])
    fun `the image of the application does not decide about its restrictions`(service: String) {
        assertThat(services.getValue(service))
            .containsEntry("user", "10001:10001")
            .containsEntry("read_only", true)
            .containsEntry("cap_drop", listOf("ALL"))
            .containsEntry("security_opt", listOf("no-new-privileges:true"))
            .doesNotContainKeys("ports", "privileged", "cap_add")
    }

    @Test
    fun `the image of the application can only write to the access log`() {
        val app = services.getValue("app")
        assertThat(app).containsEntry("volumes", listOf("access-log:/var/log/sigma"))
        assertThat((app["environment"] as Map<*, *>)["SIGMA_ACCESS_LOG"])
            .isEqualTo("/var/log/sigma")
        assertThat(services.getValue("wartung")).doesNotContainKey("volumes")
        assertThat(compose.getValue("volumes")).containsKey("access-log")
    }

    @Test
    fun `every container reaches only what it needs`() {
        assertThat(networks("web")).containsExactly("edge", "web-app")
        assertThat(networks("app")).containsExactly("web-app", "database")
        assertThat(networks("wartung")).containsExactly("database")
        assertThat(networks("db")).containsExactly("database")
        assertThat(services.filterValues { "ports" in it }.keys).containsExactly("web")
    }

    @ParameterizedTest
    @ValueSource(strings = ["web-app", "database"])
    fun `the internal networks have no way to the VM and to the internet`(network: String) {
        assertThat(compose.getValue("networks")[network])
            .containsEntry("internal", true)
            .containsEntry("enable_ipv6", false)
            .containsEntry(
                "driver_opts",
                mapOf("com.docker.network.bridge.gateway_mode_ipv4" to "isolated"),
            )
    }

    @Test
    fun `memory and processes of every container are limited`() {
        assertThat(services).hasSize(4).allSatisfy { _, service ->
            assertThat(service).containsKeys("mem_limit", "pids_limit")
        }
    }
}
