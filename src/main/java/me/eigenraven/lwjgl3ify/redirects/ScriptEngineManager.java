package me.eigenraven.lwjgl3ify.redirects;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.script.ScriptEngine;
import javax.script.ScriptEngineFactory;

/**
 * Redirect replacement for {@link javax.script.ScriptEngineManager} that guarantees the embedded OpenJDK Nashorn
 * engine is discoverable even when mods pass {@code null}, a non-mod ClassLoader, or run on Java 17+ where the built-in
 * JDK Nashorn was removed (#232, #235).
 */
public class ScriptEngineManager extends javax.script.ScriptEngineManager {

    private static final String NASHORN_FACTORY_CLASS = "org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory";
    private static final String[] EXTRA_ALIASES = new String[] { "JavaScript", "javascript", "js", "ECMAScript",
        "ecmascript", "Nashorn", "nashorn" };

    private ScriptEngineFactory fallbackNashornFactory;

    public ScriptEngineManager() {
        super(resolveClassLoader(null));
        registerEmbeddedEngines();
    }

    public ScriptEngineManager(ClassLoader loader) {
        super(resolveClassLoader(loader));
        registerEmbeddedEngines();
    }

    private static ClassLoader resolveClassLoader(ClassLoader loader) {
        if (loader != null) {
            return loader;
        }

        ClassLoader contextLoader = Thread.currentThread()
            .getContextClassLoader();
        if (contextLoader != null) {
            return contextLoader;
        }

        ClassLoader ownLoader = ScriptEngineManager.class.getClassLoader();
        if (ownLoader != null) {
            return ownLoader;
        }

        return ClassLoader.getSystemClassLoader();
    }

    private void registerEmbeddedEngines() {
        if (hasJavaScriptEngineFactory()) {
            return;
        }

        ScriptEngineFactory factory = createFactory(NASHORN_FACTORY_CLASS);
        if (factory == null) {
            return;
        }
        this.fallbackNashornFactory = factory;

        for (String name : factory.getNames()) {
            registerEngineName(name, factory);
        }
        for (String alias : EXTRA_ALIASES) {
            registerEngineName(alias, factory);
        }

        for (String extension : factory.getExtensions()) {
            registerEngineExtension(extension, factory);
        }

        for (String mimeType : factory.getMimeTypes()) {
            registerEngineMimeType(mimeType, factory);
        }
    }

    private boolean hasJavaScriptEngineFactory() {
        for (ScriptEngineFactory factory : getEngineFactories()) {
            if (factory == null) {
                continue;
            }
            List<String> names = factory.getNames();
            if (names == null) {
                continue;
            }
            for (String name : names) {
                if ("JavaScript".equalsIgnoreCase(name) || "js".equalsIgnoreCase(name)
                    || "nashorn".equalsIgnoreCase(name)
                    || "ecmascript".equalsIgnoreCase(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public ScriptEngine getEngineByName(String shortName) {
        ScriptEngine engine = super.getEngineByName(shortName);
        if (engine == null && shortName != null && isJavaScriptAlias(shortName)) {
            if (this.fallbackNashornFactory == null) {
                this.fallbackNashornFactory = createFactory(NASHORN_FACTORY_CLASS);
            }
            if (this.fallbackNashornFactory != null) {
                try {
                    return this.fallbackNashornFactory.getScriptEngine();
                } catch (Throwable t) {
                    org.lwjglx.LWJGLUtil.log("Failed to create the Nashorn script engine: " + t);
                }
            }
        }
        return engine;
    }

    private static boolean isJavaScriptAlias(String name) {
        final String lower = name.trim()
            .toLowerCase(Locale.ROOT);
        return "javascript".equals(lower) || "js".equals(lower)
            || "ecmascript".equals(lower)
            || "nashorn".equals(lower)
            || "application/javascript".equals(lower)
            || "text/javascript".equals(lower);
    }

    private static ScriptEngineFactory createFactory(String factoryClassName) {
        for (ClassLoader loader : candidateClassLoaders()) {
            try {
                Class<?> factoryClass = Class.forName(factoryClassName, true, loader);
                return ScriptEngineFactory.class.cast(
                    factoryClass.getDeclaredConstructor()
                        .newInstance());
            } catch (ClassNotFoundException ignored) {
                // Try the next class loader.
            } catch (ReflectiveOperationException | LinkageError | ClassCastException ignored) {
                // ServiceLoader would ignore broken providers, so match that behavior here.
            }
        }
        return null;
    }

    private static List<ClassLoader> candidateClassLoaders() {
        List<ClassLoader> classLoaders = new ArrayList<>();
        addClassLoader(
            classLoaders,
            Thread.currentThread()
                .getContextClassLoader());
        addClassLoader(classLoaders, ScriptEngineManager.class.getClassLoader());
        addClassLoader(classLoaders, ClassLoader.getSystemClassLoader());
        return classLoaders;
    }

    private static void addClassLoader(List<ClassLoader> classLoaders, ClassLoader classLoader) {
        if (classLoader == null || classLoaders.contains(classLoader)) {
            return;
        }
        classLoaders.add(classLoader);
    }
}
