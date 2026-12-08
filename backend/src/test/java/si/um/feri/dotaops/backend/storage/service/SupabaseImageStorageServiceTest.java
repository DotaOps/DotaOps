package si.um.feri.dotaops.backend.storage.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.config.properties.SupabaseStorageProperties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class SupabaseImageStorageServiceTest {

    private static final UUID PROFILE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID TOURNAMENT_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final String BASE = "https://project.supabase.co/storage/v1";

    @Test
    void storeTournamentImageUploadsImageToTheImagesBucket() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SupabaseImageStorageService service = new SupabaseImageStorageService(properties(), builder);
        MockMultipartFile image = new MockMultipartFile("image", "cover.png", "image/png", new byte[] {1, 2, 3});

        server.expect(requestTo(allOf(
                        startsWith(BASE + "/object/dotaops-images/tournaments/" + TOURNAMENT_ID + "/image/"),
                        endsWith(".png"))))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("apikey", "service-role-key"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-role-key"))
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(new byte[] {1, 2, 3}))
                .andRespond(withSuccess());

        StoredImage stored = service.storeTournamentImage(TOURNAMENT_ID, image);

        assertThat(stored.path()).startsWith("tournaments/" + TOURNAMENT_ID + "/image/").endsWith(".png");
        assertThat(stored.publicUrl()).startsWith(BASE + "/object/public/dotaops-images/tournaments/");
        server.verify();
    }

    @Test
    void storeTournamentImageRejectsNonImageFile() {
        SupabaseImageStorageService service = new SupabaseImageStorageService(properties(), RestClient.builder());
        MockMultipartFile file = new MockMultipartFile("image", "cover.txt", "text/plain", new byte[] {1});

        assertThatThrownBy(() -> service.storeTournamentImage(TOURNAMENT_ID, file))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Tournament image must be a png, jpeg or webp image.");
    }

    @Test
    void createSignedUploadUrlUsesTheSignEndpointWithoutUpsert() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SupabaseImageStorageService service = new SupabaseImageStorageService(properties(), builder);
        String path = "profiles/" + PROFILE_ID + "/avatar-" + UUID.randomUUID() + ".png";

        server.expect(requestTo(BASE + "/object/upload/sign/avatars/" + path))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("apikey", "service-role-key"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-role-key"))
                .andExpect(headerDoesNotExist("x-upsert"))
                .andRespond(withSuccess(
                        "{\"url\":\"/object/upload/sign/avatars/" + path + "?token=signed-token\"}",
                        MediaType.APPLICATION_JSON));

        SignedStorageUpload upload = service.createSignedUploadUrl("avatars", path);

        assertThat(upload.bucket()).isEqualTo("avatars");
        assertThat(upload.path()).isEqualTo(path);
        assertThat(upload.signedUrl())
                .isEqualTo(BASE + "/object/upload/sign/avatars/" + path + "?token=signed-token")
                .doesNotContain("service-role-key");
        assertThat(upload.token()).isEqualTo("signed-token");
        assertThat(upload.publicUrl()).isEqualTo(BASE + "/object/public/avatars/" + path);
        assertThat(upload.expiresInSeconds()).isEqualTo(7200);
        server.verify();
    }

    @Test
    void objectInfoReadsSizeTypeAndCreationTime() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SupabaseImageStorageService service = new SupabaseImageStorageService(properties(), builder);
        String path = "profiles/" + PROFILE_ID + "/avatar-x.png";

        server.expect(requestTo(BASE + "/object/info/avatars/" + path))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-role-key"))
                .andRespond(withSuccess(
                        """
                        {"name":"%s","size":1234,"content_type":"image/png",
                         "created_at":"2026-12-08T10:00:00.000Z"}
                        """.formatted(path),
                        MediaType.APPLICATION_JSON));

        StoredObjectInfo info = service.objectInfo("avatars", path).orElseThrow();

        assertThat(info.sizeBytes()).isEqualTo(1234);
        assertThat(info.contentType()).isEqualTo("image/png");
        assertThat(info.createdAt()).isEqualTo(OffsetDateTime.parse("2026-12-08T10:00:00Z"));
        server.verify();
    }

    @Test
    void objectInfoFallsBackToMetadataAndIsEmptyForAMissingObject() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SupabaseImageStorageService service = new SupabaseImageStorageService(properties(), builder);

        server.expect(requestTo(BASE + "/object/info/avatars/profiles/a/avatar.webp"))
                .andRespond(withSuccess(
                        "{\"metadata\":{\"size\":10,\"mimetype\":\"image/webp\"}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE + "/object/info/avatars/profiles/a/missing.png"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"statusCode\":\"404\",\"error\":\"not_found\"}"));

        StoredObjectInfo info = service.objectInfo("avatars", "profiles/a/avatar.webp").orElseThrow();

        assertThat(info.sizeBytes()).isEqualTo(10);
        assertThat(info.contentType()).isEqualTo("image/webp");
        assertThat(info.createdAt()).isNull();
        assertThat(service.objectInfo("avatars", "profiles/a/missing.png")).isEmpty();
        server.verify();
    }

    @Test
    void readHeadAsksForARangeAndReturnsAtMostThatManyBytes() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SupabaseImageStorageService service = new SupabaseImageStorageService(properties(), builder);

        server.expect(requestTo(BASE + "/object/avatars/profiles/a/avatar.png"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.RANGE, "bytes=0-11"))
                .andRespond(withSuccess(new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14},
                        MediaType.IMAGE_PNG));

        byte[] head = service.readHead("avatars", "profiles/a/avatar.png", 12);

        assertThat(head).hasSize(12).startsWith(1, 2, 3);
        server.verify();
    }

    @Test
    void deleteObjectsSendsThePathsAsPrefixes() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SupabaseImageStorageService service = new SupabaseImageStorageService(properties(), builder);

        server.expect(requestTo(BASE + "/object/team-assets"))
                .andExpect(method(HttpMethod.DELETE))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-role-key"))
                .andExpect(content().json("{\"prefixes\":[\"teams/a/logo-1.png\",\"teams/a/banner-2.jpg\"]}"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        service.deleteObjects("team-assets", List.of("teams/a/logo-1.png", "/teams/a/banner-2.jpg"));
        service.deleteObjects("team-assets", List.of());

        server.verify();
    }

    @Test
    void requiresSupabaseStorageConfiguration() {
        SupabaseImageStorageService service = new SupabaseImageStorageService(
                new SupabaseStorageProperties(null, "service-role-key", "dotaops-images", "avatars", "team-assets"),
                RestClient.builder());

        assertThat(service.isConfigured()).isFalse();
        assertThatThrownBy(() -> service.objectInfo("avatars", "profiles/a/avatar.png"))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Supabase image storage is not configured.");
    }

    private static SupabaseStorageProperties properties() {
        return new SupabaseStorageProperties(
                "https://project.supabase.co/",
                "service-role-key",
                "dotaops-images",
                "avatars",
                "team-assets");
    }
}
