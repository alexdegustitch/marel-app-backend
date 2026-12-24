package com.aleksandarparipovic.marel_app.product_family.dto;

import java.util.List;

/**
 * What archiving a family would do, said before the dialog asks for a password.
 *
 * @param blockers one sentence per reason it cannot be archived now; empty = it can
 * @param types    how many live types would go into the archive with it
 * @param products how many live products would go too, in a type or directly in the family
 */
public record ProductFamilyArchivePreview(List<String> blockers, long types, long products) {
}
