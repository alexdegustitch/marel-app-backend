package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.auth.CustomUserDetails;
import com.aleksandarparipovic.marel_app.file.FileStorage;
import com.aleksandarparipovic.marel_app.role.RoleRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.user.User;
import com.aleksandarparipovic.marel_app.user.UserAccountStatus;
import com.aleksandarparipovic.marel_app.user.UserRepository;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Photos and the files behind them.
 *
 * <p>A photo is changed by whoever may change what it pictures: a family's or a
 * type's by the šifarnici (APP_SETTING_MANAGE), a product's by PRODUCT_MANAGE.
 * Uploading stays open to everybody signed in, because the profile photo comes
 * in the same way; deleting a file directly is only tidying up one's OWN unused
 * upload.
 */
@Transactional
class CataloguePhotosFollowWhatTheyPictureIT extends AbstractIntegrationTest {

    @Autowired private WebApplicationContext context;
    @Autowired private EntityManager em;
    @Autowired private UserRepository userRepository;
    @Autowired private RoleRepository roleRepository;
    /** The bytes are not the subject here; the disk stays untouched. */
    @MockitoBean private FileStorage storage;

    private MockMvc mvc;

    private CustomUserDetails commercial;
    private CustomUserDetails otherCommercial;
    private CustomUserDetails supervisor;

    private long family;
    private long type;
    private long product;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        commercial = account("commercial");
        otherCommercial = account("commercial");
        supervisor = account("supervisor");

        family = insert("INSERT INTO product_families (name) VALUES ('IT-Porodica') RETURNING id");
        type = insert("INSERT INTO product_types (family_id, name, code) VALUES (" + family + ", 'IT-Tip', 'IT-T') RETURNING id");
        product = insert("INSERT INTO products (product_name) VALUES ('IT-Proizvod') RETURNING id");
    }

    private CustomUserDetails account(String roleName) {
        long n = System.nanoTime();
        User saved = userRepository.save(User.builder()
                .username("foto-" + n)
                .firstName("Foto")
                .lastName("Test")
                .emailAddress("foto-" + n + "@example.rs")
                .role(roleRepository.findByRoleNameIgnoreCase(roleName).orElseThrow())
                .accountStatus(UserAccountStatus.ACTIVE)
                .active(true)
                .build());
        return new CustomUserDetails(saved);
    }

    private long insert(String sql) {
        return ((Number) em.createNativeQuery(sql).getSingleResult()).longValue();
    }

    private long aFile(Long uploadedBy) {
        return insert("INSERT INTO files (storage_key, content_type, uploaded_by) VALUES ('it/" + System.nanoTime()
                + "', 'image/png', " + uploadedBy + ") RETURNING id");
    }

    private long anImage(String ownerColumn, long ownerId) {
        return insert("INSERT INTO images (file_id, " + ownerColumn + ") VALUES (" + aFile(null) + ", " + ownerId + ") RETURNING id");
    }

    private boolean fileExists(long id) {
        em.flush();
        return ((Number) em.createNativeQuery("SELECT count(*) FROM files WHERE id = " + id).getSingleResult()).longValue() == 1;
    }

    private int status(RequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockMultipartFile png() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", out);
        return new MockMultipartFile("file", "slika.png", "image/png", out.toByteArray());
    }

    /** Every photo write, each on a fresh image, as the given account. */
    private void expectPhotoWrites(CustomUserDetails who, boolean allowed) throws Exception {
        SoftAssertions softly = new SoftAssertions();
        for (var owner : List.of(
                new Object[]{"product-families", "product_family_id", family},
                new Object[]{"product-types", "product_type_id", type},
                new Object[]{"products", "product_id", product})) {
            String segment = (String) owner[0];
            String column = (String) owner[1];
            long ownerId = (Long) owner[2];

            int attach = status(json(post("/api/" + segment + "/" + ownerId + "/images"),
                    "{\"fileId\":" + aFile(null) + "}").with(user(who)));
            int update = status(json(patch("/api/images/" + anImage(column, ownerId)), "{\"altText\":\"x\"}").with(user(who)));
            int detach = status(delete("/api/images/" + anImage(column, ownerId)).with(user(who)));

            for (var result : List.of(new Object[]{"attach", attach}, new Object[]{"update", update}, new Object[]{"detach", detach})) {
                var check = softly.assertThat((Integer) result[1]).as(result[0] + " on " + segment);
                if (allowed) check.isBetween(200, 299); else check.isEqualTo(403);
            }
        }
        softly.assertAll();
    }

    @Test
    @DisplayName("commercial staff change no catalogue photo, with 403")
    void commercialChangesNoPhoto() throws Exception {
        expectPhotoWrites(commercial, false);
    }

    @Test
    @DisplayName("the supervisor changes them all")
    void supervisorChangesEveryPhoto() throws Exception {
        expectPhotoWrites(supervisor, true);
    }

    @Test
    @DisplayName("everybody still sees the photos and the bytes behind them")
    void commercialStillReads() throws Exception {
        long image = anImage("product_id", product);
        long file = ((Number) em.createNativeQuery("SELECT file_id FROM images WHERE id = " + image).getSingleResult()).longValue();
        when(storage.openStream(anyString())).thenReturn(new ByteArrayInputStream(new byte[]{1}));

        assertThat(status(get("/api/products/" + product + "/images").with(user(commercial)))).isEqualTo(200);
        assertThat(status(get("/api/product-families/" + family + "/images").with(user(commercial)))).isEqualTo(200);
        assertThat(status(get("/api/files/" + file).with(user(commercial)))).isEqualTo(200);
        assertThat(status(get("/api/files/" + file + "/content").with(user(commercial)))).isEqualTo(200);
    }

    @Test
    @DisplayName("anybody uploads; the upload is signed, and only its uploader deletes it")
    void ownUploadIsTidiedByItsUploaderOnly() throws Exception {
        String body = mvc.perform(multipart("/api/files").file(png()).param("folder", "avatars").with(user(commercial)))
                .andReturn().getResponse().getContentAsString();
        long file = ((Number) JsonPath.read(body, "$.id")).longValue();
        em.flush();
        assertThat(((Number) em.createNativeQuery("SELECT uploaded_by FROM files WHERE id = " + file)
                .getSingleResult()).longValue()).isEqualTo(commercial.getId());

        assertThat(status(delete("/api/files/" + file).with(user(otherCommercial)))).isEqualTo(403);
        assertThat(status(delete("/api/files/" + file).with(user(supervisor)))).isEqualTo(403);
        assertThat(fileExists(file)).isTrue();

        assertThat(status(delete("/api/files/" + file).with(user(commercial)))).isEqualTo(204);
        assertThat(fileExists(file)).isFalse();
    }

    @Test
    @DisplayName("a file shown in the catalogue is not deleted around its photo — not even by its uploader")
    void catalogueFileGoesOnlyThroughItsPhoto() throws Exception {
        long file = aFile(supervisor.getId());
        assertThat(status(json(post("/api/products/" + product + "/images"), "{\"fileId\":" + file + "}")
                .with(user(supervisor)))).isEqualTo(200);

        assertThat(status(delete("/api/files/" + file).with(user(supervisor)))).isEqualTo(409);
        assertThat(fileExists(file)).isTrue();
    }

    @Test
    @DisplayName("a file from before uploads were signed belongs to nobody who can prove it")
    void unsignedFileIsNotDeletedDirectly() throws Exception {
        long file = aFile(null);
        assertThat(status(delete("/api/files/" + file).with(user(supervisor)))).isEqualTo(403);
        assertThat(fileExists(file)).isTrue();
    }
}
