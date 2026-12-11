package jp.automation.javaskill;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Composition root. Concrete adapters are instantiated only here; core and
 * application services depend solely on contracts passed to constructors.
 */
public final class CliComposition {
    private CliComposition() {}

    public static CliApplication fileSystem(Path knowledgeRoot) throws IOException {
        JsonInput json = new LocalJsonInput();
        KnowledgeRepository repository = new FileKnowledgeRepository(knowledgeRoot, json);
        RuleConditionEvaluator conditions = new TrivalentRuleConditionEvaluator(
                new NumericVersionComparator());
        ContextValidator contexts = new ContextValidator(repository);
        ModulePlanner planner = new ModulePlanner(repository, contexts, conditions);
        ProjectPolicyService policies = new ProjectPolicyService(repository, conditions);
        return new CliApplication(json,
                new OntologyValidator(repository, conditions), planner,
                new RuleSelectionService(repository, contexts, planner, conditions, policies),
                policies, new LibraryComparisonService(),
                new EvidenceVerificationService(repository, new Sha256EvidenceFileIntegrity()),
                new ContextDiscoveryService(repository, new LocalProjectSourceCatalog(),
                        new DefaultTechnologySignalCatalog(), RuntimeEnvironment.system()),
                RuntimeEnvironment.system());
    }
}
