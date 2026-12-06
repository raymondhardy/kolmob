package net.sourceforge.kolmafia;

import static internal.helpers.Player.withEffect;
import static internal.helpers.Player.withProperty;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import net.sourceforge.kolmafia.objectpool.EffectPool;
import net.sourceforge.kolmafia.persistence.ConsumablesDatabase;
import org.junit.jupiter.api.Test;

/** Kolmob: the diet planner asks for average adventures with or without Ode to Booze and milk, not just the current effects. */
public class KolmobAverageAdventuresTest {
  @Test
  public void milkAddsFiveToFood() {
    var horseradish = ConsumablesDatabase.getConsumableByName("jumping horseradish");

    assertThat(KolDiet.averageAdventures(horseradish, false, false), is(5.5));
    assertThat(KolDiet.averageAdventures(horseradish, false, true), is(10.5));
  }

  @Test
  public void odeAddsOnePerDrunkToBooze() {
    var wine = ConsumablesDatabase.getConsumableByName("Sacramento wine");

    assertThat(KolDiet.averageAdventures(wine, false, false), is(5.5));
    assertThat(KolDiet.averageAdventures(wine, true, false), is(6.5));
  }

  @Test
  public void takesOdeOutWhenItIsActive() {
    var wine = ConsumablesDatabase.getConsumableByName("Sacramento wine");

    try (var _ = withEffect(EffectPool.ODE, 5)) {
      assertThat(KolDiet.averageAdventures(wine, false, false), is(5.5));
      assertThat(KolDiet.averageAdventures(wine, true, false), is(6.5));
    }
  }

  @Test
  public void takesMilkOutWhenItIsActive() {
    var horseradish = ConsumablesDatabase.getConsumableByName("jumping horseradish");

    try (var _ = withProperty("milkOfMagnesiumActive", true)) {
      assertThat(KolDiet.averageAdventures(horseradish, false, false), is(5.5));
      assertThat(KolDiet.averageAdventures(horseradish, false, true), is(10.5));
    }
  }
}
