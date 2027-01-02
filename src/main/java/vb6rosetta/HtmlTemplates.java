package vb6rosetta;

import freemarker.core.HTMLOutputFormat;
import freemarker.template.Configuration;
import freemarker.template.SimpleObjectWrapper;
import freemarker.template.TemplateException;
import freemarker.template.TemplateExceptionHandler;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

final class HtmlTemplates {
    static final String PROJECT_URL = "https://github.com/pienpienpienpaonpaon/VB6Rosetta";
    private static final Configuration CONFIGURATION = configuration();

    private HtmlTemplates() {}

    static Path write(String templateName, Map<String, Object> model, Path output)
            throws IOException {
        var templateModel = new LinkedHashMap<>(model);
        templateModel.putIfAbsent("toolVersion", AppVersion.version());
        templateModel.putIfAbsent("toolUrl", PROJECT_URL);
        var page = new StringWriter();
        try {
            CONFIGURATION.getTemplate(templateName).process(templateModel, page);
        } catch (TemplateException error) {
            throw new IOException("HTML template failed: " + templateName, error);
        }
        return Files.writeString(output, page.toString(), StandardCharsets.UTF_8);
    }

    private static Configuration configuration() {
        var configuration = new Configuration(Configuration.VERSION_2_3_35);
        configuration.setClassForTemplateLoading(HtmlTemplates.class, "/templates");
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setLocale(Locale.ROOT);
        configuration.setLocalizedLookup(false);
        configuration.setNumberFormat("computer");
        configuration.setOutputFormat(HTMLOutputFormat.INSTANCE);
        configuration.setAutoEscapingPolicy(Configuration.FORCE_AUTO_ESCAPING_POLICY);
        configuration.setObjectWrapper(new SimpleObjectWrapper(Configuration.VERSION_2_3_35));
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        return configuration;
    }
}
