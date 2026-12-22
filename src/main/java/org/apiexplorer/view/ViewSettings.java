package org.apiexplorer.view;

import org.apiexplorer.domain.SettingKey;
import org.apiexplorer.service.SettingService;

/**
 * What the user wants to see of a response.
 *
 * @param outline whether the parts of the model are on the left of the table
 */
record ViewSettings(boolean table, boolean tree, boolean raw, boolean headers, boolean request, boolean outline, boolean details,
                    boolean groupColumns, boolean hideEmptyColumns) {

    static ViewSettings of(SettingService settings) {
        final var tree = settings.isOn(SettingKey.TREE_VIEW);
        final var raw = settings.isOn(SettingKey.RAW_VIEW);
        // When all of them are off, after a change by hand, there would be nothing to see
        final var table = settings.isOn(SettingKey.TABLE_VIEW) || !tree && !raw;
        return new ViewSettings(table, tree, raw, settings.isOn(SettingKey.HEADERS_VIEW), settings.isOn(SettingKey.REQUEST_VIEW),
            settings.isOn(SettingKey.TABLE_OUTLINE), settings.isOn(SettingKey.TABLE_DETAILS),
            settings.isOn(SettingKey.TABLE_GROUP_COLUMNS), settings.isOn(SettingKey.TABLE_HIDE_EMPTY_COLUMNS));
    }

}
