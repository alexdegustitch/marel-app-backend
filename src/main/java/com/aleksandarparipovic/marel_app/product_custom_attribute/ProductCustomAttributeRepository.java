package com.aleksandarparipovic.marel_app.product_custom_attribute;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProductCustomAttributeRepository extends JpaRepository<ProductCustomAttribute, Long> {

    List<ProductCustomAttribute> findByProduct_IdOrderBySortOrderAscNameAsc(Long productId);
}
