package vb6rosetta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

record ScreenIr(Meta meta, Form form, List<Control> controls, CodeIr code) {
    ScreenIr {
        controls = controls == null ? List.of() : List.copyOf(controls);
    }

    ScreenIr(Meta meta, Form form, List<Control> controls) {
        this(meta, form, controls, null);
    }

    record Meta(
            String sourceFile,
            List<Warning> warnings,
            String parseMode,
            String codeParseEngine,
            String toolVersion) {
        Meta {
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }

        Meta(String sourceFile, List<Warning> warnings, String parseMode, String codeParseEngine) {
            this(sourceFile, warnings, parseMode, codeParseEngine, null);
        }

        Meta(String sourceFile, List<Warning> warnings) {
            this(sourceFile, warnings, null, null, null);
        }
    }

    record Warning(int line, String target, String message) {}

    record Form(
            String name,
            String caption,
            Integer scaleMode,
            Integer clientWidthTwips,
            Integer clientHeightTwips,
            List<String> resourceProperties,
            String type,
            boolean mdiChild,
            RuntimeScale runtimeScale,
            Font font,
            List<Menu> menus,
            List<ResourceReference> resourceReferences) {
        Form {
            caption = caption == null ? "" : caption;
            resourceProperties =
                    resourceProperties == null ? List.of() : List.copyOf(resourceProperties);
            menus = menus == null ? List.of() : List.copyOf(menus);
            resourceReferences =
                    resourceReferences == null ? List.of() : List.copyOf(resourceReferences);
        }

        Form(
                String name,
                String caption,
                Integer scaleMode,
                Integer clientWidthTwips,
                Integer clientHeightTwips,
                List<String> resourceProperties) {
            this(
                    name,
                    caption,
                    scaleMode,
                    clientWidthTwips,
                    clientHeightTwips,
                    resourceProperties,
                    "VB.Form",
                    false,
                    null,
                    null,
                    List.of(),
                    List.of());
        }
    }

    record RuntimeScale(
            Integer mode, String unit, String left, String top, String width, String height) {}

    record Font(
            String name,
            Double size,
            Integer charset,
            Integer weight,
            Boolean underline,
            Boolean italic,
            Boolean strikethrough) {}

    record ResourceReference(
            String property, String file, String offset, int line, Boolean exists) {}

    record DataBinding(
            String dataSource,
            String dataField,
            int line,
            String target,
            String targetType,
            Integer targetLine) {}

    record Menu(
            String name,
            String caption,
            Integer index,
            int line,
            Boolean enabled,
            Boolean visible,
            Boolean checked,
            List<Menu> children) {
        Menu {
            children = children == null ? List.of() : List.copyOf(children);
        }
    }

    record PropertyBlock(
            String name, int line, Map<String, String> props, List<PropertyBlock> children) {
        PropertyBlock {
            props = props == null ? Map.of() : Map.copyOf(props);
            children = children == null ? List.of() : List.copyOf(children);
        }
    }

    record Bounds(Integer left, Integer top, Integer width, Integer height) {}

    record Tabs(
            int activePage,
            List<String> captions,
            List<Boolean> enabled,
            List<Boolean> savedControlEnabled) {
        Tabs {
            captions = captions == null ? List.of() : List.copyOf(captions);
            enabled = enabled == null ? List.of() : List.copyOf(enabled);
            savedControlEnabled =
                    savedControlEnabled == null
                            ? List.of()
                            : Collections.unmodifiableList(new ArrayList<>(savedControlEnabled));
        }

        Tabs(int activePage, List<String> captions) {
            this(
                    activePage,
                    captions,
                    Collections.nCopies(captions.size(), true),
                    Collections.nCopies(captions.size(), null));
        }
    }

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
            List<Control> children,
            Font font,
            Boolean enabled,
            Boolean tabMemberEnabled,
            boolean previewEnabled,
            List<ResourceReference> resourceReferences,
            DataBinding dataBinding,
            List<PropertyBlock> propertyBlocks,
            Integer endLine) {
        Control {
            props = props == null ? Map.of() : Map.copyOf(props);
            resourceProperties =
                    resourceProperties == null ? List.of() : List.copyOf(resourceProperties);
            children = children == null ? List.of() : List.copyOf(children);
            resourceReferences =
                    resourceReferences == null ? List.of() : List.copyOf(resourceReferences);
            propertyBlocks = propertyBlocks == null ? List.of() : List.copyOf(propertyBlocks);
        }

        Control(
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
            this(
                    name,
                    type,
                    index,
                    line,
                    tabIndex,
                    tabPage,
                    boundsTwips,
                    props,
                    tabs,
                    resourceProperties,
                    children,
                    null,
                    null,
                    null,
                    !"0".equals(props.get("enabled")),
                    List.of(),
                    null,
                    List.of(),
                    null);
        }

        String displayName() {
            return index == null ? name : "%s(%d)".formatted(name, index);
        }
    }
}
