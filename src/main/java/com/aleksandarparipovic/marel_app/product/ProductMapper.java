package com.aleksandarparipovic.marel_app.product;

import com.aleksandarparipovic.marel_app.display_name.DisplayNameEntityType;
import com.aleksandarparipovic.marel_app.display_name.DisplayNameService;
import com.aleksandarparipovic.marel_app.product.dto.ProductBaseRow;
import com.aleksandarparipovic.marel_app.product.dto.ProductOptionDto;
import com.aleksandarparipovic.marel_app.product_type.ProductType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ProductMapper {

    private final DisplayNameService displayNames;

    /**
     * The name a dropdown shows is the same one the rest of the UI shows —
     * the stored override, or the product name with its subtype. Two products
     * differing only in subtype used to render as identical options.
     */
    public ProductOptionDto toDtoOption(Product p){
        return new ProductOptionDto(p.getId(), effectiveDisplayName(p), p.isVirtual());
    }

    public ProductBaseRow toBaseRow(Product p) {
        ProductType type = p.getProductType();
        Long typeId = type != null ? type.getId() : null;
        String typeName = type != null ? type.getName() : null;
        Long familyId = p.getFamily() != null ? p.getFamily().getId() : null;
        String familyName = p.getFamily() != null ? p.getFamily().getName() : null;

        return new ProductBaseRow(
                p.getId(),
                p.getProductName(),
                p.getProductCode(),
                p.getDescription(),
                p.isActive(),
                typeId,
                typeName,
                familyId,
                familyName,
                p.getCatalogNumber(),
                p.getSubtype(),
                p.getSupervisorName(),
                effectiveDisplayName(p),
                p.isVirtual(),
                p.getArchivedAt(),
                p.getBaseCode(),
                p.getStandard(),
                p.getNote(),
                p.getProductGroup()
        );
    }

    /**
     * What the UI shows for a product, FOR THE CURRENT VIEWER: the viewer's
     * role's own name for it when one is kept, else the product name — and the
     * subtype ALWAYS rides along after whichever won (the owner's rule: the
     * override renames the product, it never hides the kod). Code that must
     * stay viewer-independent (emails, exports) uses
     * {@link #standardDisplayName(Product)} instead.
     */
    public String effectiveDisplayName(Product p) {
        String base = displayNames.overrideForViewer(DisplayNameEntityType.PRODUCT, p.getId())
                .orElseGet(p::getProductName);
        String subtype = p.getSubtype();
        return (subtype != null && !subtype.isBlank()) ? base + " " + subtype : base;
    }

    /**
     * The viewer-independent name: the product name with the subtype appended
     * when there is one — never a trailing space when there is not. (The global
     * display_name override was dropped by V86; roles keep their own names now.)
     */
    public String standardDisplayName(Product p) {
        String name = p.getProductName();
        String subtype = p.getSubtype();
        return (subtype != null && !subtype.isBlank()) ? name + " " + subtype : name;
    }
}
