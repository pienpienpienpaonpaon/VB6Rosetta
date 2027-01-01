package vb6rosetta;

record ModuleIr(Meta meta, CodeIr code) {
    record Meta(
            String sourceFile,
            String kind,
            String name,
            String parseMode,
            String codeParseEngine) {}
}
