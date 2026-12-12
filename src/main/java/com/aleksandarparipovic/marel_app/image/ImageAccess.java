package com.aleksandarparipovic.marel_app.image;

import com.aleksandarparipovic.marel_app.config.security.AppPermission;
import com.aleksandarparipovic.marel_app.config.security.PermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who may change a photo: whoever may change what it pictures.
 *
 * <p>Registered as {@code imageAccess} so {@link ImageController} can ask it from
 * {@code @PreAuthorize}. A family's or a type's photo belongs to the šifarnici
 * (APP_SETTING_MANAGE); a product's or a variant's to the product
 * (PRODUCT_MANAGE) — the same split the owners' own writes follow.
 */
@Component("imageAccess")
@RequiredArgsConstructor
public class ImageAccess {

    private final ImageRepository imageRepository;
    private final PermissionService permissions;

    /** Attaching, addressed by the owner's path segment. An unknown owner is refused. */
    public boolean mayWriteOwner(String ownerTypeSegment) {
        ImageOwnerType ownerType;
        try {
            ownerType = ImageOwnerType.fromPathSegment(ownerTypeSegment);
        } catch (IllegalArgumentException ex) {
            return false;
        }
        return permissions.hasPermission(permissionFor(ownerType));
    }

    /**
     * Updating or detaching one image, addressed by its own id. An image that
     * does not exist is let through so the service answers 404 instead of a
     * misleading 403; there is nothing behind it to protect.
     */
    @Transactional(readOnly = true)
    public boolean mayWriteImage(Long imageId) {
        return imageRepository.findById(imageId)
                .map(image -> permissions.hasPermission(permissionFor(ownerOf(image))))
                .orElse(true);
    }

    static AppPermission permissionFor(ImageOwnerType ownerType) {
        return switch (ownerType) {
            case PRODUCT_FAMILY, PRODUCT_TYPE -> AppPermission.APP_SETTING_MANAGE;
            case PRODUCT, PRODUCT_VARIANT -> AppPermission.PRODUCT_MANAGE;
            // The worker's page is one door: whoever may open it edits it
            // (SecurityConfig puts /api/employees/** behind EMPLOYEE_VIEW).
            case EMPLOYEE -> AppPermission.EMPLOYEE_VIEW;
        };
    }

    private static ImageOwnerType ownerOf(Image image) {
        if (image.getProductFamily() != null) return ImageOwnerType.PRODUCT_FAMILY;
        if (image.getProductType() != null) return ImageOwnerType.PRODUCT_TYPE;
        if (image.getProductVariant() != null) return ImageOwnerType.PRODUCT_VARIANT;
        if (image.getEmployee() != null) return ImageOwnerType.EMPLOYEE;
        return ImageOwnerType.PRODUCT;
    }
}
