package de.btegermany.terraplusminus;

import com.google.gson.Gson;
import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.graph.Exclusion;
import org.eclipse.aether.repository.RemoteRepository;
import org.jspecify.annotations.NonNull;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@SuppressWarnings({"UnstableApiUsage", "unused"})
public class PluginLibrariesLoader implements PluginLoader {
    @Override
    public void classloader(@NonNull PluginClasspathBuilder classpathBuilder) {
        MavenLibraryResolver resolver = new MavenLibraryResolver();
        PluginLibraries pluginLibraries = load();
        pluginLibraries.asDependencies().forEach(resolver::addDependency);
        pluginLibraries.asRepositories().forEach(resolver::addRepository);
        classpathBuilder.addLibrary(resolver);
    }

    private PluginLibraries load() {
        try (var in = getClass().getResourceAsStream("/paper-libraries.json")) {
            assert in != null;
            return new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), PluginLibraries.class);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private record PluginLibraries(Map<String, String> repositories, List<String> dependencies) {
        public Stream<Dependency> asDependencies() {
            var artifacts = dependencies.stream()
                    .map(DefaultArtifact::new)
                    .toList();

            return artifacts.stream().map(artifact ->
                    new Dependency(artifact, null)
                            .setExclusions(artifacts.stream()
                                    .filter(other -> !other.equals(artifact))
                                    .map(other -> new Exclusion(
                                            other.getGroupId(),
                                            other.getArtifactId(),
                                            other.getClassifier(),
                                            other.getExtension()
                                    ))
                                    .distinct()
                                    .toList()
                            )
            );
        }

        public Stream<RemoteRepository> asRepositories() {
            return repositories.entrySet().stream()
                    .filter(e -> !e.getValue().contains("repo.papermc.io"))
                    .sorted(Comparator.comparingInt(
                            e -> e.getKey().endsWith("_central_proxy") ? 0 : 1
                    ))
                    .map(e -> new RemoteRepository.Builder(
                            e.getKey(), "default", e.getValue()
                    ).build());
        }
    }
}