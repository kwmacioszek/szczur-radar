package pl.szczurradar.api.posts;

import java.util.List;

/**
 * A page of the catalogue of targets ({@link TargetCatalog#page}).
 *
 * @param items the targets of the page, in the order asked for
 * @param total the targets after the name's condition, on every page
 * @param counts the posts of each scope for the period and the name's condition
 */
public record TargetCatalogPage(List<TargetRow> items, long total, ScopeCounts counts) {
}
