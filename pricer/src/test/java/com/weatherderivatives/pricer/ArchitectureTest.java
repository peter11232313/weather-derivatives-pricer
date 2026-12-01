package com.weatherderivatives.pricer;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.weatherderivatives.archfixture.a1.domain.SpringAnnotatedDomain;
import com.weatherderivatives.archfixture.a2.domain.AdapterDependentDomain;
import com.weatherderivatives.archfixture.a3.domain.HiddenClockDomain;
import com.weatherderivatives.archfixture.a4.domain.alpha.Alpha;
import com.weatherderivatives.archfixture.a5.adapter.out.file.InboundDependentAdapter;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Architecture rules A1–A5 of spec 009a, checked on the production classes, and shown to be
 * non-vacuous on deliberately breaking fixtures in {@code com.weatherderivatives.archfixture}.
 */
class ArchitectureTest {

  private static final String ROOT = "com.weatherderivatives.pricer";
  private static final String APPLICATION_CLASS = ROOT + ".PricerApplication";
  private static final List<String> OLD_PACKAGES =
      List.of("api", "data", "index", "contract", "model", "backtest");

  /** A1, DM1: the domain is framework-free. */
  static final ArchRule A1_DOMAIN_FRAMEWORK_FREE =
      noClasses()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "org.springframework..", "jakarta..", "com.fasterxml.jackson..", "tools.jackson..");

  /** A2, D1: the domain depends only inward. */
  static final ArchRule A2_DOMAIN_DEPENDS_ONLY_INWARD =
      noClasses()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("..adapter..", "..application..", "..config..")
          .orShould()
          .dependOnClassesThat()
          .haveFullyQualifiedName(APPLICATION_CLASS);

  /**
   * A3, DM8 and D2: no hidden clock or randomness in the domain. {@code callMethod} without
   * parameter types matches only the no-argument overload, so {@code now(Clock)} stays allowed.
   */
  static final ArchRule A3_NO_HIDDEN_CLOCK_OR_RANDOM =
      noClasses()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .callMethod(LocalDate.class, "now")
          .orShould()
          .callMethod(LocalDateTime.class, "now")
          .orShould()
          .callMethod(Instant.class, "now")
          .orShould()
          .callMethod(ZonedDateTime.class, "now")
          .orShould()
          .callMethod(OffsetDateTime.class, "now")
          .orShould()
          .callMethod(Clock.class, "systemUTC")
          .orShould()
          .callMethod(Clock.class, "systemDefaultZone")
          .orShould()
          .callMethod(System.class, "currentTimeMillis")
          .orShould()
          .callMethod(UUID.class, "randomUUID")
          .orShould()
          .callMethod(Math.class, "random")
          .orShould()
          .callConstructor(Random.class);

  /** A5, D5 (half): outbound adapters do not depend on inbound adapters. */
  static final ArchRule A5_OUTBOUND_NOT_ON_INBOUND =
      noClasses()
          .that()
          .resideInAPackage("..adapter.out..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage("..adapter.in..");

  private static JavaClasses production;

  /**
   * A4, D7: the second-level slices under {@code root} are free of cycles.
   *
   * @param root the root package
   * @return the rule
   */
  static ArchRule noCycles(String root) {
    return slices().matching(root + ".(*).(*)..").should().beFreeOfCycles();
  }

  @BeforeAll
  static void importProduction() {
    production =
        new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages(ROOT);
  }

  private static JavaClasses fixtures(String set) {
    return new ClassFileImporter().importPackages("com.weatherderivatives.archfixture." + set);
  }

  private static void assertFailsNaming(ArchRule rule, JavaClasses classes, Class<?> fixture) {
    AssertionError e = assertThrows(AssertionError.class, () -> rule.check(classes));
    assertTrue(e.getMessage().contains(fixture.getName()), e.getMessage());
  }

  // --- AC3: target layout ---------------------------------------------------------------------

  @Test
  void ac3_layout_noClassInOldPackages_onlyPricerApplicationInRoot() {
    assertTrue(production.size() > 0, "no production classes imported");
    for (JavaClass javaClass : production) {
      String pkg = javaClass.getPackageName();
      for (String old : OLD_PACKAGES) {
        String oldPackage = ROOT + "." + old;
        assertTrue(
            !pkg.equals(oldPackage) && !pkg.startsWith(oldPackage + "."),
            () -> javaClass.getName() + " is still in old package " + oldPackage);
      }
    }
    List<String> rootTopLevel =
        production.stream()
            .filter(c -> c.getPackageName().equals(ROOT))
            .filter(JavaClass::isTopLevelClass)
            .map(JavaClass::getName)
            .sorted()
            .toList();
    assertEquals(List.of(APPLICATION_CLASS), rootTopLevel, "top-level classes in root package");
  }

  // --- AC4: rules pass on production ----------------------------------------------------------

  @Test
  void ac4_a1_domainFrameworkFree_passesOnProduction() {
    A1_DOMAIN_FRAMEWORK_FREE.check(production);
  }

  @Test
  void ac4_a2_domainDependsOnlyInward_passesOnProduction() {
    A2_DOMAIN_DEPENDS_ONLY_INWARD.check(production);
  }

  /** Also proves AC6: {@code OuSimulation}'s seeded generator passes A3. */
  @Test
  void ac4_a3_noHiddenClockOrRandom_passesOnProduction() {
    A3_NO_HIDDEN_CLOCK_OR_RANDOM.check(production);
  }

  @Test
  void ac4_a4_noCycles_passesOnProduction() {
    noCycles(ROOT).check(production);
  }

  @Test
  void ac4_a5_outboundNotOnInbound_passesOnProduction() {
    A5_OUTBOUND_NOT_ON_INBOUND.check(production);
  }

  // --- AC5: each rule fails on its fixture ----------------------------------------------------

  @Test
  void ac5_a1_springAnnotatedDomain_failsNamingFixture() {
    assertFailsNaming(A1_DOMAIN_FRAMEWORK_FREE, fixtures("a1"), SpringAnnotatedDomain.class);
  }

  @Test
  void ac5_a2_domainReferencingAdapter_failsNamingFixture() {
    assertFailsNaming(A2_DOMAIN_DEPENDS_ONLY_INWARD, fixtures("a2"), AdapterDependentDomain.class);
  }

  @Test
  void ac5_a3_noArgNow_failsNamingFixture() {
    assertFailsNaming(A3_NO_HIDDEN_CLOCK_OR_RANDOM, fixtures("a3"), HiddenClockDomain.class);
  }

  @Test
  void ac5_a3_nowWithClockFixture_passes() {
    A3_NO_HIDDEN_CLOCK_OR_RANDOM.check(fixtures("a3ok"));
  }

  @Test
  void ac5_a4_packagesReferencingEachOther_failsNamingFixture() {
    assertFailsNaming(
        noCycles("com.weatherderivatives.archfixture.a4"), fixtures("a4"), Alpha.class);
  }

  @Test
  void ac5_a5_outboundReferencingInbound_failsNamingFixture() {
    assertFailsNaming(A5_OUTBOUND_NOT_ON_INBOUND, fixtures("a5"), InboundDependentAdapter.class);
  }
}
