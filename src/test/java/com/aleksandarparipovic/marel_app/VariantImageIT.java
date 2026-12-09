package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.file.FileMetadata;
import com.aleksandarparipovic.marel_app.file.FileRepository;
import com.aleksandarparipovic.marel_app.image.ImageOwnerType;
import com.aleksandarparipovic.marel_app.image.ImageService;
import com.aleksandarparipovic.marel_app.image.dto.ImageAttachRequest;
import com.aleksandarparipovic.marel_app.image.dto.ImageDto;
import com.aleksandarparipovic.marel_app.product.Product;
import com.aleksandarparipovic.marel_app.product.repository.ProductRepository;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariant;
import com.aleksandarparipovic.marel_app.product_variant.ProductVariantRepository;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import com.aleksandarparipovic.marel_app.support.PayrollScenarioFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V95: a variant is the fourth image owner — same contract as the other
 * three (exactly one owner, at most one primary, ordered), and a variant's
 * photos never mix with the product's own.
 */
@Transactional
class VariantImageIT extends AbstractIntegrationTest {

    @Autowired private ImageService imageService;
    @Autowired private FileRepository fileRepository;
    @Autowired private PayrollScenarioFixture fixture;
    @Autowired private ProductRepository productRepository;
    @Autowired private ProductVariantRepository variantRepository;

    private FileMetadata aFile(String name) {
        return fileRepository.save(FileMetadata.builder()
                .storageKey("it/" + name + "-" + System.nanoTime())
                .originalFilename(name)
                .contentType("image/png")
                .sizeBytes(123L)
                .build());
    }

    private ImageAttachRequest attach(Long fileId) {
        ImageAttachRequest request = new ImageAttachRequest();
        request.setFileId(fileId);
        return request;
    }

    @Test
    @DisplayName("a variant carries its own gallery, apart from the product's")
    void variantGalleryIsItsOwn() {
        Product product = fixture.product("IT-Proizvod-slika-" + System.nanoTime());
        ProductVariant variant = variantRepository.save(ProductVariant.builder()
                .product(product)
                .label("PA varijanta")
                .signature("it-img-" + System.nanoTime())
                .build());

        ImageDto first = imageService.attach(
                ImageOwnerType.PRODUCT_VARIANT, variant.getId(), attach(aFile("pa-1.png").getId()));
        ImageDto second = imageService.attach(
                ImageOwnerType.PRODUCT_VARIANT, variant.getId(), attach(aFile("pa-2.png").getId()));
        imageService.attach(ImageOwnerType.PRODUCT, product.getId(), attach(aFile("proizvod.png").getId()));

        // The first image became primary by itself; the second queued behind it.
        assertThat(first.getPrimary()).isTrue();
        assertThat(second.getPrimary()).isFalse();
        assertThat(second.getSortOrder()).isEqualTo(1);

        List<ImageDto> variantImages = imageService.list(ImageOwnerType.PRODUCT_VARIANT, variant.getId());
        assertThat(variantImages).hasSize(2);

        // The product's own gallery does not see the variant's photos, nor vice versa.
        List<ImageDto> productImages = imageService.list(ImageOwnerType.PRODUCT, product.getId());
        assertThat(productImages).hasSize(1);
    }
}
