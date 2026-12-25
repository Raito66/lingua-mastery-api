package com.linguamastery.api;

import com.linguamastery.api.model.User;
import com.linguamastery.api.security.JwtTokenProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** 其他測試用 MockMvc，不會經過 Tomcat；網址解析和上傳大小由 Tomcat 處理，要用真的伺服器測 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RealServerTest extends IntegrationTest {

    @LocalServerPort
    private int port;
    @Autowired
    private JwtTokenProvider tokenProvider;

    @Test
    @DisplayName("網址參數編碼錯誤回 400，不顯示伺服器內部訊息")
    void malformedQueryIsBadRequest() throws Exception {
        assertThat(send("GET /api/auth/verify?token=%zz HTTP/1.1"))
                .startsWith("HTTP/1.1 400").contains("請求格式錯誤").doesNotContain("decoding");
    }

    @Test
    @DisplayName("上傳超過 5 MB 回 413")
    void largeUploadIsRejected() throws Exception {
        User owner = createUser(true);
        String token = tokenProvider.generateToken(owner.getEmail(), owner.getLoginStamp());

        // 只送標頭：伺服器看到大小就會拒絕，不會等內容
        assertThat(send("POST /api/books/%d/words/import HTTP/1.1".formatted(createBook(owner).getId()),
                "Authorization: Bearer " + token,
                "Content-Type: multipart/form-data; boundary=x",
                "Content-Length: " + (5 * 1024 * 1024 + 1)))
                .startsWith("HTTP/1.1 413").contains("檔案超過大小限制");
    }

    private String send(String... lines) throws Exception {
        try (Socket socket = new Socket("localhost", port)) {
            socket.setSoTimeout(10_000);
            String request = String.join("\r\n", lines) + "\r\nHost: localhost\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            socket.shutdownOutput(); // 表示送完了，否則 Tomcat 會等剩下的內容
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
