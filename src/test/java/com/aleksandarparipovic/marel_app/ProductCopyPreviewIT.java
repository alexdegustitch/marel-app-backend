package com.aleksandarparipovic.marel_app;

import com.aleksandarparipovic.marel_app.product_copy.ProductCopyRequest;
import com.aleksandarparipovic.marel_app.product_copy.ProductCopyService;
import com.aleksandarparipovic.marel_app.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/** Not transactional on purpose: the preview's own rollback is the subject. */
class ProductCopyPreviewIT extends AbstractIntegrationTest {

    @Autowired private ProductCopyService copyService;
    @Autowired private JdbcTemplate jdbc;

    @Test
    @DisplayName("the preview says what the copy will do and leaves nothing behind")
    void previewWritesNothing() {
        Long source = jdbc.queryForObject("INSERT INTO products (product_name) VALUES (?) RETURNING id", Long.class,
                "IT-Uzor-" + System.nanoTime());
        Long target = jdbc.queryForObject("INSERT INTO products (product_name) VALUES (?) RETURNING id", Long.class,
                "IT-Cilj-" + System.nanoTime());
        try {
            jdbc.update("INSERT INTO variant_attributes (product_id, name) VALUES (?, 'Šraf')", source);
            jdbc.update("INSERT INTO operations (product_id, op_name, norm_required) VALUES (?, 'Livenje', false)", source);
            ProductCopyRequest request = new ProductCopyRequest();
            request.setSourceProductId(source);
            request.setVariantAttributes(true);
            request.setOperations(true);

            var promised = copyService.preview(target, request);
            assertThat(promised.operations().added()).hasSize(1);
            assertThat(count("operations", target)).isZero();
            assertThat(count("variant_attributes", target)).isZero();

            assertThat(copyService.copy(target, request)).isEqualTo(promised);
            assertThat(count("operations", target)).isEqualTo(1);
        } finally {
            for (Long id : new Long[]{source, target}) {
                jdbc.update("DELETE FROM operations WHERE product_id = ?", id);
                jdbc.update("DELETE FROM variant_attributes WHERE product_id = ?", id);
                jdbc.update("DELETE FROM products WHERE id = ?", id);
            }
        }
    }

    private long count(String table, Long productId) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE product_id = ?", Long.class, productId);
    }
}
