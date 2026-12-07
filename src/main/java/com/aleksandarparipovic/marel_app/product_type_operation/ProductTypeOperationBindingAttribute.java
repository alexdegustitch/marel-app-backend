package com.aleksandarparipovic.marel_app.product_type_operation;

import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import jakarta.persistence.*;
import lombok.*;

/**
 * The template's binding WITHOUT a value (V90): the template operation is
 * determined by this ATTRIBUTE — "Štancovanje zavisi od Boje" — one row per
 * attribute, AND-semantics across rows, exactly like the product level's
 * {@code operation_variant_options} except that no option is named: a type has
 * no variants, so the concrete value does not exist yet. It is chosen when the
 * template is copied onto a product, where it lands as an ordinary
 * {@code operation_variant_options} row.
 *
 * <p>The composite FKs hold the attribute to the template operation's own type;
 * {@code productTypeId} is denormalized for them (V24/V77 pattern).
 */
@Entity
@Table(name = "product_type_operation_binding_attributes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductTypeOperationBindingAttribute {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_type_operation_id", nullable = false)
    private ProductTypeOperation operation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "variant_attribute_id", nullable = false)
    private VariantAttribute attribute;

    /** Denormalizovan za kompozitne FK-ove (V24/V77 obrazac): atribut istog tipa. */
    @Column(name = "product_type_id", nullable = false)
    private Long productTypeId;
}
