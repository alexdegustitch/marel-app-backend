package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.file.FileMetadata;
import com.aleksandarparipovic.marel_app.file.FileRepository;
import com.aleksandarparipovic.marel_app.image.Image;
import com.aleksandarparipovic.marel_app.image.ImageOwnerType;
import com.aleksandarparipovic.marel_app.image.ImageService;
import com.aleksandarparipovic.marel_app.image.dto.ImageAttachRequest;
import com.aleksandarparipovic.marel_app.image.dto.ImageDto;
import com.aleksandarparipovic.marel_app.product_family.ProductFamily;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

/** A type carries one photo; a new one takes the old one's place, file and all. */
@Transactional
class ProductTypeSingleImageIT extends AbstractIntegrationTest {

    @Autowired private ImageService imageService;
    @Autowired private FileRepository fileRepository;
    @Autowired private EntityManager em;

    private ProductType type() {
        ProductFamily family = ProductFamily.builder().name("IT-Fam-" + System.nanoTime()).build();
        em.persist(family);
        ProductType type = ProductType.builder()
                .family(family).name("IT-Tip-" + System.nanoTime()).code("T" + System.nanoTime()).build();
        em.persist(type);
        em.flush();
        return type;
    }

    private FileMetadata file() {
        return fileRepository.saveAndFlush(FileMetadata.builder()
                .storageKey("it/tip-" + System.nanoTime()).contentType("image/png").build());
    }

    private ImageAttachRequest request(FileMetadata file) {
        ImageAttachRequest request = new ImageAttachRequest();
        request.setFileId(file.getId());
        // What an older client would send for a second photo.
        request.setPrimary(false);
        return request;
    }

    @Test
    @DisplayName("attaching a second photo replaces the first and drops its file")
    void secondReplacesFirst() {
        ProductType type = type();
        FileMetadata first = file();
        FileMetadata second = file();

        imageService.attach(ImageOwnerType.PRODUCT_TYPE, type.getId(), request(first));
        ImageDto attached = imageService.attach(ImageOwnerType.PRODUCT_TYPE, type.getId(), request(second));

        assertThat(attached.getPrimary()).isTrue();
        assertThat(imageService.list(ImageOwnerType.PRODUCT_TYPE, type.getId()))
                .singleElement().satisfies(image -> assertThat(image.getFileId()).isEqualTo(second.getId()));
        assertThat(fileRepository.existsById(first.getId())).isFalse();
    }

    @Test
    @DisplayName("a family keeps one photo the same way")
    void familyToo() {
        ProductFamily family = ProductFamily.builder().name("IT-Fam-" + System.nanoTime()).build();
        em.persist(family);
        em.flush();
        imageService.attach(ImageOwnerType.PRODUCT_FAMILY, family.getId(), request(file()));
        FileMetadata second = file();
        imageService.attach(ImageOwnerType.PRODUCT_FAMILY, family.getId(), request(second));
        assertThat(imageService.list(ImageOwnerType.PRODUCT_FAMILY, family.getId()))
                .singleElement().satisfies(image -> assertThat(image.getFileId()).isEqualTo(second.getId()));
    }

    @Test
    @DisplayName("a type left with several photos from before ends up with the new one alone")
    void severalFromBefore() {
        ProductType type = type();
        em.persist(Image.builder().productType(type).file(file()).isPrimary(true).sortOrder(0).build());
        em.persist(Image.builder().productType(type).file(file()).isPrimary(false).sortOrder(1).build());
        em.flush();

        imageService.attach(ImageOwnerType.PRODUCT_TYPE, type.getId(), request(file()));
        assertThat(imageService.list(ImageOwnerType.PRODUCT_TYPE, type.getId())).hasSize(1);
    }
}
