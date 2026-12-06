package com.weatherderivatives.pricer;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tngtech.archunit.core.domain.JavaAnnotation;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.weatherderivatives.archfixture.a1.domain.SpringAnnotatedDomain;
import com.weatherderivatives.archfixture.a10.adapter.in.web.ConfigDependentController;
import com.weatherderivatives.archfixture.a2.domain.AdapterDependentDomain;
import com.weatherderivatives.archfixture.a3.domain.HiddenClockDomain;
import com.weatherderivatives.archfixture.a4.domain.alpha.Alpha;
import com.weatherderivatives.archfixture.a5.adapter.out.file.InboundDependentAdapter;
import com.weatherderivatives.archfixture.a6.application.service.SpringAnnotatedService;
import com.weatherderivatives.archfixture.a7.application.service.AdapterDependentService;
import com.weatherderivatives.archfixture.a8.adapter.in.web.PortOutDependentController;
import com.weatherderivatives.archfixture.a8.adapter.in.web.ServiceDependentController;
import com.weatherderivatives.archfixture.a9.adapter.in.web.OutboundDependentController;
import com.weatherderivatives.pricer.domain.exception.CityNotFoundException;
import com.weatherderivatives.pricer.domain.exception.InvalidRequestException;
import com.weatherderivatives.pricer.domain.exception.PricerException;
import com.weatherderivatives.pricer.domain.exception.TemperatureDataException;
import java.lang.reflect.Modifier;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Architecture rules A1–A10 of specs 009a and 009b, checked on the production classes, and shown to
 * be non-vacuous on deliberately breaking fixtures in {@code com.weatherderivatives.archfixture}.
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

  /** A6 (spec 009b): the application layer is framework-free. */
  static final ArchRule A6_APPLICATION_FRAMEWORK_FREE =
      noClasses()
          .that()
          .resideInAPackage("..application..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "org.springframework..", "jakarta..", "com.fasterxml.jackson..", "tools.jackson..");

  /** A7, D1 (spec 009b): the application layer depends only inward. */
  static final ArchRule A7_APPLICATION_DEPENDS_ONLY_INWARD =
      noClasses()
          .that()
          .resideInAPackage("..application..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("..adapter..", "..config..")
          .orShould()
          .dependOnClassesThat()
          .haveFullyQualifiedName(APPLICATION_CLASS);

  /** A8, D4 (spec 009b): inbound adapters use inbound ports only. */
  static final ArchRule A8_INBOUND_USES_INBOUND_PORTS_ONLY =
      noClasses()
          .that()
          .resideInAPackage("..adapter.in..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("..application.service..", "..application.port.out..");

  /** A9, D5 (second half, spec 009b): inbound adapters do not depend on outbound adapters. */
  static final ArchRule A9_INBOUND_NOT_ON_OUTBOUND =
      noClasses()
          .that()
          .resideInAPackage("..adapter.in..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage("..adapter.out..");

  /** A10, D6 (spec 009b): adapters do not use configuration. */
  static final ArchRule A10_ADAPTERS_NOT_ON_CONFIG =
      noClasses()
          .that()
          .resideInAPackage("..adapter..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage("..config..");

  /** Classes spec 009b puts in the hexagonal packages (string names, so this file compiles). */
  private static final List<String> HEXAGONAL_CLASSES =
      List.of(
          ROOT + ".application.port.in.PriceContractUseCase",
          ROOT + ".application.port.in.PriceContractCommand",
          ROOT + ".application.port.in.PriceContractResult",
          ROOT + ".application.port.out.TemperatureSource",
          ROOT + ".application.service.PriceContractService",
          ROOT + ".config.PricerProperties",
          ROOT + ".config.PricingConfig",
          ROOT + ".domain.pricing.OuFitWindow",
          ROOT + ".domain.pricing.LookAheadGuard",
          ROOT + ".domain.pricing.OuVarianceRatio",
          ROOT + ".adapter.out.file.ParquetTemperatureSource",
          ROOT + ".adapter.in.web.PriceWebMapper");

  /** Classes spec 006 amendment E adds for {@code POST /backtest} (string names, as above). */
  private static final List<String> BACKTEST_CLASSES =
      List.of(
          ROOT + ".application.port.in.RunBacktestUseCase",
          ROOT + ".application.port.in.RunBacktestCommand",
          ROOT + ".application.port.in.RunBacktestResult",
          ROOT + ".application.service.RunBacktestService",
          ROOT + ".adapter.in.web.BacktestController",
          ROOT + ".adapter.in.web.BacktestWebMapper",
          ROOT + ".adapter.in.web.BacktestRequest",
          ROOT + ".adapter.in.web.BacktestOuRequest",
          ROOT + ".adapter.in.web.BacktestResponse",
          ROOT + ".adapter.in.web.BacktestOuDto",
          ROOT + ".adapter.in.web.MethodSummaryDto",
          ROOT + ".adapter.in.web.TargetOutcomeDto",
          ROOT + ".adapter.in.web.ForecastDto");

  /** Classes spec 006 amendment F adds for {@code GET /cities} (string names, as above). */
  private static final List<String> CITIES_CLASSES =
      List.of(
          ROOT + ".application.port.in.ListCitiesUseCase",
          ROOT + ".application.port.in.CityData",
          ROOT + ".application.service.ListCitiesService",
          ROOT + ".adapter.in.web.CitiesController",
          ROOT + ".adapter.in.web.CitiesWebMapper",
          ROOT + ".adapter.in.web.CitiesResponse",
          ROOT + ".adapter.in.web.CityDto");

  /** Simple names that spec 009b removes from {@code adapter.in.web}. */
  private static final List<String> REMOVED_WEB_CLASSES =
      List.of(
          "PriceService",
          "TemperatureSourceConfig",
          "TemperatureSource",
          "PricerProperties",
          "OuVarianceRatio",
          "CityNotFoundException",
          "InvalidRequestException");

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

  // --- Spec 009b AC7: rules A6-A10 pass on production -----------------------------------------

  @Test
  void ac7_a6_applicationFrameworkFree_passesOnProduction() {
    A6_APPLICATION_FRAMEWORK_FREE.check(production);
  }

  @Test
  void ac7_a7_applicationDependsOnlyInward_passesOnProduction() {
    A7_APPLICATION_DEPENDS_ONLY_INWARD.check(production);
  }

  @Test
  void ac7_a8_inboundUsesInboundPortsOnly_passesOnProduction() {
    A8_INBOUND_USES_INBOUND_PORTS_ONLY.check(production);
  }

  @Test
  void ac7_a9_inboundNotOnOutbound_passesOnProduction() {
    A9_INBOUND_NOT_ON_OUTBOUND.check(production);
  }

  @Test
  void ac7_a10_adaptersNotOnConfig_passesOnProduction() {
    A10_ADAPTERS_NOT_ON_CONFIG.check(production);
  }

  // --- Spec 009b AC7: each new rule fails on its fixture --------------------------------------

  @Test
  void ac7_a6_springAnnotatedApplicationService_failsNamingFixture() {
    assertFailsNaming(A6_APPLICATION_FRAMEWORK_FREE, fixtures("a6"), SpringAnnotatedService.class);
  }

  @Test
  void ac7_a7_applicationReferencingAdapter_failsNamingFixture() {
    assertFailsNaming(
        A7_APPLICATION_DEPENDS_ONLY_INWARD, fixtures("a7"), AdapterDependentService.class);
  }

  @Test
  void ac7_a8_controllerReferencingService_failsNamingFixture() {
    assertFailsNaming(
        A8_INBOUND_USES_INBOUND_PORTS_ONLY, fixtures("a8"), ServiceDependentController.class);
  }

  @Test
  void ac7_a8_controllerReferencingPortOut_failsNamingFixture() {
    assertFailsNaming(
        A8_INBOUND_USES_INBOUND_PORTS_ONLY, fixtures("a8"), PortOutDependentController.class);
  }

  @Test
  void ac7_a8_portInAndDomainFixture_passes() {
    A8_INBOUND_USES_INBOUND_PORTS_ONLY.check(fixtures("a8ok"));
  }

  @Test
  void ac7_a9_inboundReferencingOutbound_failsNamingFixture() {
    assertFailsNaming(
        A9_INBOUND_NOT_ON_OUTBOUND, fixtures("a9"), OutboundDependentController.class);
  }

  @Test
  void ac7_a10_adapterReferencingConfig_failsNamingFixture() {
    assertFailsNaming(A10_ADAPTERS_NOT_ON_CONFIG, fixtures("a10"), ConfigDependentController.class);
  }

  // --- Spec 009b AC7: hexagonal layout --------------------------------------------------------

  @Test
  void ac7_layout_hexagonalClassesInPlace_oldClassesGone() {
    List<String> missing = new ArrayList<>();
    for (String name : HEXAGONAL_CLASSES) {
      if (!production.contain(name)) {
        missing.add(name);
      }
    }
    List<String> stillThere = new ArrayList<>();
    for (String simpleName : REMOVED_WEB_CLASSES) {
      String name = ROOT + ".adapter.in.web." + simpleName;
      if (production.contain(name)) {
        stillThere.add(name);
      }
    }
    List<String> springAnnotated = new ArrayList<>();
    for (JavaClass javaClass : production) {
      String pkg = javaClass.getPackageName();
      if (!pkg.equals(ROOT + ".application") && !pkg.startsWith(ROOT + ".application.")) {
        continue;
      }
      List<JavaAnnotation<?>> annotations = new ArrayList<>(javaClass.getAnnotations());
      javaClass.getMembers().forEach(m -> annotations.addAll(m.getAnnotations()));
      for (JavaAnnotation<?> a : annotations) {
        if (a.getRawType().getPackageName().startsWith("org.springframework")) {
          springAnnotated.add(javaClass.getName() + " @" + a.getRawType().getName());
        }
      }
    }
    assertTrue(missing.isEmpty(), () -> "missing hexagonal classes: " + missing);
    assertTrue(stillThere.isEmpty(), () -> "classes still in adapter.in.web: " + stillThere);
    assertTrue(
        springAnnotated.isEmpty(), () -> "Spring annotations in application: " + springAnnotated);
  }

  // --- Spec 006 amendment E AC9: backtest layout ----------------------------------------------

  @Test
  void ac9_layout_backtestClassesInPlace() {
    List<String> missing = new ArrayList<>();
    for (String name : BACKTEST_CLASSES) {
      if (!production.contain(name)) {
        missing.add(name);
      }
    }
    assertTrue(missing.isEmpty(), () -> "missing backtest classes: " + missing);
  }

  // --- Spec 006 amendment F AC7: cities layout ----------------------------------------------

  @Test
  void amendmentF_layout_citiesClassesInPlace() {
    List<String> missing = new ArrayList<>();
    for (String name : CITIES_CLASSES) {
      if (!production.contain(name)) {
        missing.add(name);
      }
    }
    assertTrue(missing.isEmpty(), () -> "missing cities classes: " + missing);
  }

  // --- Spec 009b AC6: exceptions --------------------------------------------------------------

  @Test
  void ac6_exceptions_arePricerExceptionsInDomainException() {
    String domainException = ROOT + ".domain.exception";
    assertTrue(Modifier.isAbstract(PricerException.class.getModifiers()), "PricerException");
    assertTrue(RuntimeException.class.isAssignableFrom(PricerException.class));
    assertEquals(domainException, PricerException.class.getPackageName());
    for (Class<?> type :
        List.of(
            TemperatureDataException.class,
            CityNotFoundException.class,
            InvalidRequestException.class)) {
      assertTrue(PricerException.class.isAssignableFrom(type), type::getName);
      assertEquals(domainException, type.getPackageName(), type::getName);
      assertFalse(Modifier.isAbstract(type.getModifiers()), type::getName);
    }
  }
}
