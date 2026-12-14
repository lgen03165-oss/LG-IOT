package com.mlr.module.iot.service.video.snapshot;

import com.mlr.framework.tenant.core.context.TenantContextHolder;
import com.mlr.module.infra.api.file.FileApi;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okio.Buffer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class VideoSnapshotFilesTest {
    private static final byte[] JPEG = {(byte) 255, (byte) 216, 1, 2, (byte) 255, (byte) 217};
    private static final String NAME = "video-snapshot-3-1234.jpg";
    private static final String DIRECTORY = "iot-video/124";
    private static final String MIME = "image/jpeg";
    private final FileApi fileApi = mock(FileApi.class);

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void storesThroughUnifiedInfraWithoutLegacyCredential() {
        TenantContextHolder.setTenantId(124L);
        String address = "https://bucket.example/iot-video/124/snapshot.jpg";
        when(fileApi.createFile(JPEG, NAME, DIRECTORY, MIME)).thenReturn(address);
        try (var files = new VideoSnapshotFiles("http://infra.example", "")) {
            ReflectionTestUtils.setField(files, "fileApi", fileApi);
            assertEquals(address, files.createFile(JPEG, NAME));
        }
    }

    @Test
    void readsLegacyFileByIdWithExistingAuthorization() throws Exception {
        try (var server = new MockWebServer()) {
            server.start();
            UUID id = UUID.randomUUID();
            try (var files = new VideoSnapshotFiles(server.url("/").toString(), "private-test-credential")) {
                server.enqueue(new MockResponse().setBody(new Buffer().write(JPEG)));
                assertArrayEquals(JPEG, files.content(124L, id));
                var request = server.takeRequest();
                assertEquals("/internal/v1/infra/files/" + id + "/content", request.getPath());
                assertEquals("124", request.getHeader("X-Tenant-Id"));
                assertEquals("Bearer private-test-credential", request.getHeader("Authorization"));
            }
        }
    }

    @Test
    void rejectsMissingTemporaryOrInvalidAddresses() {
        TenantContextHolder.setTenantId(124L);
        try (var files = new VideoSnapshotFiles("http://infra.example", "")) {
            ReflectionTestUtils.setField(files, "fileApi", fileApi);
            for (String url : new String[]{null, "", "/images/test.jpg", "mlr-infra:" + UUID.randomUUID(),
                    "https://bucket.example/test.jpg?Expires=123&Signature=test",
                    "https://user:secret@bucket.example/test.jpg", "https://bucket.example/test.jpg#fragment"}) {
                when(fileApi.createFile(JPEG, NAME, DIRECTORY, MIME)).thenReturn(url);
                assertThrows(RuntimeException.class, () -> files.createFile(JPEG, NAME));
            }
        }
    }

    @Test
    void rejectsNonImagesBeforeIssuingRpc() {
        TenantContextHolder.setTenantId(124L);
        try (var files = new VideoSnapshotFiles("http://infra.example", "")) {
            ReflectionTestUtils.setField(files, "fileApi", fileApi);
            assertThrows(RuntimeException.class, () -> files.createFile(new byte[]{1, 2, 3}, NAME));
            verifyNoInteractions(fileApi);
        }
    }
}
