package com.cloudalbum.arch;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

@AnalyzeClasses(packages = "com.cloudalbum", importOptions = ImportOption.DoNotIncludeTests.class)
class ModuleBoundaryTest {

    @ArchTest
    static final ArchRule common_is_leaf =
            noClasses().that().resideInAPackage("..common..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "..acc..", "..library..", "..storage..", "..indexing..", "..vie..",
                            "..organize..", "..share..", "..sync..", "..search..", "..ai..",
                            "..imp..", "..system..");

    @ArchTest
    static final ArchRule no_cycles =
            slices().matching("com.cloudalbum.(*)..").should().beFreeOfCycles();

    @ArchTest
    static final ArchRule api_must_not_touch_entities =
            noClasses().that().resideInAPackage("..api..")
                    .and().resideOutsideOfPackage("..vie.api..")
                    .should().dependOnClassesThat().resideInAPackage("..domain..");

    @ArchTest
    static final ArchRule spi_does_not_depend_on_adapters =
            noClasses().that().resideInAPackage("..spi..")
                    .should().dependOnClassesThat().resideInAnyPackage("..adapter..", "..service..");
}