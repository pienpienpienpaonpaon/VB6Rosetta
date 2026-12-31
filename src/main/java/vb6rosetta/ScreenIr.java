package vb6rosetta;

import java.util.List;
import java.util.Map;

record ScreenIr(Meta meta, Form form, List<Control> controls) {
    record Meta(String sourceFile, List<Warning> warnings) {}

    record Warning(int line, String target, String message) {}

    record Form(
            String name,
            String caption,
            Integer scaleMode,
            Integer clientWidthTwips,
            Integer clientHeightTwips,
            List<String> resourceProperties) {}

    record Bounds(Integer left, Integer top, Integer width, Integer height) {}

    record Tabs(int activePage, List<String> captions) {}

    record Control(
            String name,
            String type,
            Integer index,
            int line,
            Integer tabIndex,
            Integer tabPage,
            Bounds boundsTwips,
            Map<String, String> props,
            Tabs tabs,
            List<String> resourceProperties,
            List<Control> children) {
        String displayName() {
            return index == null ? name : "%s(%d)".formatted(name, index);
        }
    }
}
