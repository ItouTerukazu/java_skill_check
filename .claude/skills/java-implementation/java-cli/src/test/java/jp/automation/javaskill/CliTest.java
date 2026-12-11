package jp.automation.javaskill;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Offline dependency-free regression tests; executed with the same JDK as the CLI. */
public final class CliTest {
    private static int count;
    private static void eq(Object a,Object b,String message){if(!java.util.Objects.equals(a,b))throw new AssertionError(message+": "+a+" != "+b);count++;}
    private static void yes(boolean value,String message){if(!value)throw new AssertionError(message);count++;}
    private static Map<String,Object> o(Object... xs){return JsonValues.obj(xs);}
    private static Map<String,Object> p(String name){return o("op","fact","name",name);}
    private static Map<String,Object> t(String name){return o("op","technology","id",name);}
    private static void file(Path root,String rel,Object value) throws Exception {Path path=root.resolve(rel);Files.createDirectories(path.getParent());Files.writeString(path,Json.stringify(value));}
    private static Map<String,Object> descriptor(String name,String layer,Map<String,Object> activation,String id){return o("id","cko-dm-java-"+name,"label_ja",name,"definition_ja",name,"layer",layer,"maturity","mature","status","proposed","version","0.5.0","evidence_refs",List.of("source"),"activation",activation,"path","modules/"+name+".json","domains",List.of(id.split("-")[0]),"rule_ids",List.of(id));}
    private static Map<String,Object> rule(String id,Map<String,Object> predicate){return o("id",id,"domain",id.split("-")[0],"label_ja",id,"definition_ja",id+" rule","maturity","mature","evidence_refs",List.of("source"),"status","active","version","0.5.0","normative_level","should","normative_scope","engineering_guidance","applicability",predicate,"expected_outcome","expected","evidence_required",List.of("execution log"),"on_fail","correct or review","verification_methods",List.of(o("type","execution","description_ja","test")),"effect","unmeasured");}
    private static Path setup(Path tmp) throws Exception {
        var mods=List.of(descriptor("common","core",o("op","const","value",true),"VERIFY-01"),descriptor("spring","adapter",t("spring-framework"),"TX-40"),descriptor("kafka","adapter",t("kafka"),"EVENT-40"),descriptor("jdk21","jdk",o("op","and","args",List.of(t("jdk-runtime"),o("op","version_at_least","id","jdk-runtime","version","21"))),"CONC-40"),descriptor("preview","experimental",p("preview_api"),"RUNTIME-40"));
        var manifest=o("schema_version",2,"id","fixture","label_ja","fixture","definition_ja","fixture","maturity","mature","evidence_refs",List.of("source"),"status","proposed","version","0.5.0","scope","fixture","source_file","evidence-sources.json","technology_profiles_file","technology-catalog.json","source_reviews_file","source-reviews.json","fact_catalog",List.of("preview_api","http_api","external_input"),"technology_catalog",List.of("jdk-runtime","spring-framework","kafka"),"profiles",o("default",List.of("VERIFY")),"modules",mods);
        manifest.put("core_crosswalk_file","cko-core-crosswalk-v0.5.0.json");
        var schemaFiles=o("manifest","ontology.schema.json","module","module.schema.json","context","context.schema.json","source_reviews","source-reviews.schema.json","technology_catalog","technology-catalog.schema.json");
        schemaFiles.put("rule_history","rule-history.schema.json");
        schemaFiles.put("rule_content","rule-content-history.schema.json");
        manifest.put("rule_content_file","rule-content-history.json");
        manifest.put("schema_files",schemaFiles);
        manifest.put("rule_history_file","rule-history.json");
        file(tmp,"ontology.json",manifest);
        file(tmp,"rule-history.json",o("schema_version",2,"version","0.5.0","baseline",o("version","0.5.0","source_revision","a".repeat(40),"reason","fixture","rule_ids",mods.stream().flatMap(d -> JsonValues.strings(d.get("rule_ids")).stream()).toList()),"transitions",List.of()));
        for(Object name:schemaFiles.values())file(tmp,(String)name,o("$schema","https://json-schema.org/draft/2020-12/schema","properties",o("schema_version",o("const",2))));
        var crosswalkModules=new ArrayList<Object>();
        var crosswalkIds=new ArrayList<String>();
        for(var d:mods){crosswalkIds.add((String)d.get("id"));crosswalkModules.add(o("id",d.get("id"),"version","0.5.0","module_path",d.get("path"),"layer",d.get("layer"),"rule_ids",d.get("rule_ids"),"coverage_domains",d.get("domains"),"evidence_refs",List.of("source"),"upper_category_refs",List.of("fixture-core")));}
        file(tmp,"cko-core-crosswalk-v0.5.0.json",o("meta",o("version","0.5.0"),"domain_modules",crosswalkModules,"upper_categories",List.of(o("id","fixture-core","version","0.5.0","linked_module_refs",crosswalkIds,"evidence_refs",List.of("source")))));
        for(var d:mods){String id=JsonValues.str(d.get("id"));String name=JsonValues.str(d.get("path"));file(tmp,name,o("schema_version",2,"id",id,"label_ja",d.get("label_ja"),"definition_ja",d.get("definition_ja"),"layer",d.get("layer"),"maturity","mature","status","proposed","version","0.5.0","evidence_refs",List.of("source"),"rules",List.of(rule(JsonValues.strings(d.get("rule_ids")).get(0),o("op","const","value",true)))));}
        var bodyFingerprints=o();
        for(var d:mods){String rid=JsonValues.strings(d.get("rule_ids")).get(0);bodyFingerprints.put(rid,RuleContentHistory.fingerprint(d,rule(rid,o("op","const","value",true))));}
        file(tmp,"rule-content-history.json",o("schema_version",2,"version","0.5.0","algorithm","sha256-utf16-framed-v1","baseline",o("version","0.5.0","source_revision","a".repeat(40),"reason","fixture","fingerprints",bodyFingerprints),"transitions",List.of()));
        file(tmp,"evidence-sources.json",o("schema_version",2,"id","sources","label_ja","sources","definition_ja","sources","maturity","mature","status","proposed","version","0.5.0","evidence_refs",List.of("source"),"sources",List.of(o("id","source","title","official document","url","https://example.org/spec","version","1","scope","test","checked_on","2026-12-10","evidence_type","official_documentation","limits","fixture"))));
        var entries=new ArrayList<Object>();for(String tech:List.of("jdk-runtime","spring-framework","kafka")){
            var refs=new ArrayList<String>();for(var d:mods)if(tech.equals(JsonValues.map(d.get("activation")).get("id")))refs.add((String)d.get("id"));
            entries.add(o("id",tech,"label_ja",tech,"definition_ja",tech,"kind",tech.startsWith("jdk")?"jdk":"framework","maturity","mature","evidence_refs",List.of("source"),"status","active","version","0.5.0","module_refs",refs,"activation_on",List.of("used","candidate"),"excluded_on",List.of("absent","unknown"),"supported_versions","TBD","reconsider_when","changed"));
        }
        file(tmp,"technology-catalog.json",o("schema_version",2,"id","tech","label_ja","tech","definition_ja","tech","maturity","mature","evidence_refs",List.of("source"),"status","proposed","version","0.5.0","entries",entries));
        var weights=o("authority",0.25,"verifiability",0.20,"impact",0.20,"consistency",0.15,"transparency",0.10,"novelty",0.10);
        var scores=o("authority",4,"verifiability",4,"impact",4,"consistency",4,"transparency",4,"novelty",4);
        file(tmp,"source-reviews.json",o("schema_version",2,"id","reviews","label_ja","reviews","definition_ja","reviews","maturity","provisional","evidence_refs",List.of("source"),"status","proposed","version","0.5.0","weights",weights,"methodology","fixture","assessments",List.of(o("id","review:source","label_ja","source","definition_ja","source","maturity","provisional","evidence_refs",List.of("source"),"status","proposed","version","0.5.0","source_id","source","year",null,"scores",scores,"weighted_score",4.0,"decision","adopt","decision_reason","fixture","reconsider_if","changed","assessment_level","fixture","source_limitations","fixture"))));
        return tmp;
    }
    private static Map<String,Object> context(Map<String,Object> technologies){return o("schema_version",2,"language","java","facts",o(),"technologies",technologies,"profiles",List.of("default"));}
    private static CliApplication.Result run(Path root,String... a) throws Exception {return CliComposition.fileSystem(root).execute(new ArrayList<>(List.of(a)));}
    private static void test(Path tmp) throws Exception {
        OntologyValidator validator = new OntologyValidator(new FileKnowledgeRepository(tmp,new LocalJsonInput()), new TrivalentRuleConditionEvaluator(new NumericVersionComparator()));
        var validation=validator.validate();
        eq(validation.get("rule_count"),5,"manifest validation");
        eq(JsonValues.map(validation.get("rule_history")).get("live_rules"),5,"rule history validation");
        eq(JsonValues.map(validation.get("rule_content_history")).get("live_fingerprints"),5,"rule content history validation");
        var c=context(o("spring-framework",o("status","used","version","7.0"),"kafka",o("status","absent"),"jdk-runtime",o("status","used","version","17")));
        Path cx=tmp.resolve("c.json");Files.writeString(cx,Json.stringify(c));
        eq(run(tmp,"validate").exitCode(),0,"validate CLI");
        var plan=JsonValues.map(run(tmp,"modules","plan","--context",cx.toString()).json());
        var status=JsonValues.map(plan.get("counts"));eq(status.get("not_applicable"),2,"kafka + jdk21 inactive");
        var selected=JsonValues.map(run(tmp,"rules","select","--context",cx.toString()).json());
        eq(selected.get("total_returned"),2,"only core + spring");
        yes(JsonValues.list(selected.get("rows")).stream().noneMatch(r->"EVENT-40".equals(JsonValues.map(r).get("id"))),"kafka excluded");
        eq(JsonValues.map(JsonValues.list(selected.get("rows")).get(0)).get("validation_status"),"not_run","selection cannot certify");
        eq(run(tmp,"rules","show","VERIFY-01").exitCode(),0,"rule lookup");
        var unknown=JsonValues.map(run(tmp,"modules","plan","--context",writeContext(tmp,context(o())).toString()).json());
        yes(!JsonValues.list(unknown.get("unresolved")).isEmpty(),"unknown explainable");
        var cand=context(o("spring-framework",o("status","candidate","version","7.0")));
        var output=JsonValues.map(run(tmp,"rules","select","--context",writeContext(tmp,cand).toString()).json());
        yes(JsonValues.list(output.get("candidate_rule_ids")).contains("TX-40"),"candidate != adoption");
        var exp=context(o());exp.put("facts",o("preview_api",true));
        var expOut=JsonValues.map(run(tmp,"rules","select","--context",writeContext(tmp,exp).toString()).json());
        yes(!JsonValues.list(expOut.get("rows")).toString().contains("RUNTIME-40"),"experimental disabled");
        var enabled=JsonValues.map(run(tmp,"rules","select","--context",writeContext(tmp,exp).toString(),"--include-experimental").json());
        yes(JsonValues.list(enabled.get("rows")).toString().contains("RUNTIME-40"),"experimental explicit");
        var r=rule("POL-FOO-01",p("http_api"));r.remove("domain");r.remove("normative_scope");r.remove("effect");r.put("clause","2.1");r.put("conflicts_with",List.of("VERIFY-01"));
        var policy=o("schema_version",2,"id","example","label_ja","example","definition_ja","example","maturity","provisional","status","proposed","version","1.0.0","source_locator","example/contract","sources",List.of(o("id","policy:example","title","Example","version","1.0.0","locator","example/contract","type","project_policy")),"evidence_refs",List.of("policy:example"),"rules",List.of(r));
        r.put("version","1.0.0");r.put("evidence_refs",List.of("policy:example"));r.put("applicability",o("op","fact","name","http_api"));
        var pctx=context(o());pctx.put("facts",o("http_api",true));Path pp=tmp.resolve("policy.json");Files.writeString(pp,Json.stringify(policy));
        var conflict=JsonValues.map(run(tmp,"rules","select","--context",writeContext(tmp,pctx).toString(),"--policy",pp.toString()).json());
        eq(JsonValues.list(conflict.get("unresolved_policy_conflicts")).size(),1,"explicit conflicts are not silently overridden");
        Files.writeString(tmp.resolve("evidence.txt"),"ok");
        var digest=MessageDigest.getInstance("SHA-256").digest("ok".getBytes(java.nio.charset.StandardCharsets.UTF_8));StringBuilder sha=new StringBuilder();for(byte b:digest)sha.append(String.format("%02x",b&255));
        var proof=o("schema_version",2,"ontology_version","0.5.0","claimed_revision","fixture","checks",List.of(o("id","VERIFY-01","claimed_result","pass","evidence",List.of(o("path","evidence.txt","sha256",sha.toString())))));
        Path pr=tmp.resolve("proof.json");Files.writeString(pr,Json.stringify(proof));
        eq(run(tmp,"evidence-verify","--results",pr.toString(),"--root",tmp.toString()).exitCode(),0,"evidence hash okay");
        eq(JsonValues.map(JsonValues.list(JsonValues.map(run(tmp,"evidence-verify","--results",pr.toString(),"--root",tmp.toString()).json()).get("rows")).get(0)).get("semantic_verification"),"not_run","hash not semantic proof");
        JsonValues.map(JsonValues.list(proof.get("checks")).get(0)).put("evidence",List.of(o("path","evidence.txt","sha256","a".repeat(64))));Files.writeString(pr,Json.stringify(proof));
        eq(run(tmp,"evidence-verify","--results",pr.toString(),"--root",tmp.toString()).exitCode(),1,"mismatched hash exit1");
        Path app=tmp.resolve("app");Files.createDirectories(app);Files.writeString(app.resolve("pom.xml"),"<project><groupId>org.springframework</groupId><artifactId>spring-boot-starter-web</artifactId><maven.compiler.release>17</maven.compiler.release></project>");
        var scan=JsonValues.map(run(tmp,"context","detect","--root",app.toString()).json());
        var tech=JsonValues.map(JsonValues.map(scan.get("context")).get("technologies"));
        eq(JsonValues.map(tech.get("spring-framework")).get("status"),"unknown","dependency cannot force used");
        yes(Boolean.FALSE.equals(scan.get("executed_build")),"context detector is read-only");
        // Rejection of duplicate object keys, invalid JSON and out-of-range numeric data.
        try{Json.parse("{\"a\":1,\"a\":2}");throw new AssertionError("duplicate keys accepted");}catch(IllegalArgumentException expected){count++;}
        try{Json.parse("[01]");throw new AssertionError("leading zero accepted");}catch(IllegalArgumentException expected){count++;}
    }
    private static Path writeContext(Path tmp,Map<String,Object> context) throws Exception {Path p=tmp.resolve("temp-context.json");Files.writeString(p,Json.stringify(context));return p;}
    public static void main(String[] args) throws Exception {
        if(args.length>1)throw new IllegalArgumentException("expected at most one real knowledge root");
        Path tmp=Files.createTempDirectory("java-skill-cli-test-");
        try{test(setup(tmp));
            count += new CatalogContractTest(tmp).verify();
            count += new ProductRuleEvaluationTest().verify();
            Path java=Path.of(System.getProperty("java.home"),"bin","java");
            if(!Files.isRegularFile(java))java=java.resolveSibling("java.exe");
            yes(Files.isRegularFile(java),"same runtime JDK launcher exists");
            Path classpath=Path.of(Cli.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path log=tmp.resolve("subprocess.log");
            Process process=new ProcessBuilder(java.toString(),"-cp",classpath.toString(),"jp.automation.javaskill.Cli","--knowledge-root",tmp.toString(),"validate")
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            boolean done=process.waitFor(30,TimeUnit.SECONDS);
            if(!done){process.destroyForcibly();process.waitFor(5,TimeUnit.SECONDS);}
            yes(done&&process.exitValue()==0,"subprocess with same runtime JDK: "+Files.readString(log));
            System.out.println(Json.stringify(o("tests_passed",count,"java_runtime",RuntimeEnvironment.system().describe(),"status","passed","minimum_source_release",17)));
        }finally{try(var files=Files.walk(tmp)){for(Path p:files.sorted((a,b)->b.getNameCount()-a.getNameCount()).toList())Files.deleteIfExists(p);}}
        if(args.length==1){
            var repository=new FileKnowledgeRepository(Path.of(args[0]),new LocalJsonInput());
            var structure=new OntologyValidator(repository,new TrivalentRuleConditionEvaluator(new NumericVersionComparator())).validate();
            System.out.println(Json.stringify(structure));
            System.out.println(Json.stringify(KnowledgeCoverageTest.verify(repository)));
            Path knowledgeRoot = Path.of(args[0]).toAbsolutePath().normalize();
            Path assetsRoot = knowledgeRoot.resolveSibling("assets");
            System.out.println(Json.stringify(new LegacyCatalogContractTest(repository).verifyFull(knowledgeRoot, assetsRoot)));
            if ("0.6.0".equals(repository.manifest().get("version"))) {
                System.out.println("RefinedKnowledgeTest passed=" + new RefinedKnowledgeTest(repository).verify());
            }
        }
    }
}
