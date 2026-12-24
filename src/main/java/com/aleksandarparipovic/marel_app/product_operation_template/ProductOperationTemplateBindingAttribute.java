package com.aleksandarparipovic.marel_app.product_operation_template;

import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttribute;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * The template is determined by this ATTRIBUTE; the value is chosen when an
 * operation is made from it. The composite FKs hold the attribute to the
 * template's own product, which is why {@code productId} is repeated here.
 */
@Entity
@Table(name = "product_operation_template_attributes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ProductOperationTemplateBindingAttribute {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_operation_template_id", nullable = false)
    private ProductOperationTemplate operation;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "variant_attribute_id", nullable = false)
    private VariantAttribute attribute;

    @Column(name = "product_id", nullable = false)
    private Long productId;
}
