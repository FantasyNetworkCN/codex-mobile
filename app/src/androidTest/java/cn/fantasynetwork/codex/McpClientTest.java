package cn.fantasynetwork.codex;

import static org.junit.Assert.assertEquals;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;

@RunWith(AndroidJUnit4.class)
public class McpClientTest {
    @Test
    public void discoversToolsFromStdioServer() throws Exception {
        McpServerConfig config = new McpServerConfig();
        config.name = "test";
        config.transport = McpServerConfig.TRANSPORT_STDIO;
        config.command = "/system/bin/sh";
        config.args = Arrays.asList(
                "-c",
                "while IFS= read -r line; do "
                        + "case \"$line\" in "
                        + "*\\\"method\\\":\\\"initialize\\\"*) "
                        + "echo '{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":"
                        + "{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                        + "\"serverInfo\":{\"name\":\"test\",\"version\":\"1\"}}}' ;; "
                        + "*\\\"method\\\":\\\"tools/list\\\"*) "
                        + "echo '{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"tools\":"
                        + "[{\"name\":\"echo\",\"description\":\"Echo\","
                        + "\"inputSchema\":{\"type\":\"object\"}}]}}' ;; "
                        + "esac; done"
        );
        config.startupTimeoutSec = 5;

        McpClient.Discovery discovery = McpClient.discover(config);
        assertEquals(1, discovery.tools.length());
        assertEquals("echo", discovery.tools.getJSONObject(0).getString("name"));
    }
}
