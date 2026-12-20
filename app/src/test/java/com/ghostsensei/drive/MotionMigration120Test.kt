package com.ghostsensei.drive
import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.ghostsensei.drive.ui.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class MotionMigration120Test {
 private val ctx=ApplicationProvider.getApplicationContext<Application>()
 @Before fun setup(){
  ctx.getSharedPreferences("ghost_ui",0).edit().clear().apply()
  ctx.getSharedPreferences("ghost_themes_v3",0).edit().clear().apply()
  Settings.Global.putFloat(ctx.contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)
  MotionSettings::class.java.getDeclaredField("loaded").apply{isAccessible=true}.setBoolean(MotionSettings,false)
 }
 @Test fun loadDoesNotWidenLegacyBackgroundOff(){
  ctx.getSharedPreferences("ghost_themes_v3",0).edit().putString("motion","OFF").apply()
  ctx.getSharedPreferences("ghost_ui",0).edit().putString("anim_speed","FAST").putString("anim_style","ZOOM").apply()
  MotionSettings.load(ctx)
  assertEquals(MotionCfg(AnimSpeed.FAST,AnimStyle.ZOOM),MotionSettings.now)
  assertEquals("OFF",ctx.getSharedPreferences("ghost_themes_v3",0).getString("motion",null))
 }
 @Test fun explicitGlobalChoiceUnifies(){
  MotionSettings.load(ctx);MotionSettings.set(ctx,AnimSpeed.OFF,AnimStyle.FADE)
  assertEquals("OFF",ctx.getSharedPreferences("ghost_themes_v3",0).getString("motion",null))
  MotionSettings.set(ctx,AnimSpeed.SLOW,AnimStyle.SLIDE)
  assertEquals("FULL",ctx.getSharedPreferences("ghost_themes_v3",0).getString("motion",null))
  assertEquals(MotionCfg(AnimSpeed.SLOW,AnimStyle.SLIDE),MotionSettings.now)
 }
 @Test fun accessibilityOffIsEffectiveNotDestructive(){
  MotionSettings.load(ctx);MotionSettings.set(ctx,AnimSpeed.FAST,AnimStyle.ZOOM)
  Settings.Global.putFloat(ctx.contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,0f)
  assertTrue(MotionSettings.now.off)
  assertEquals("FAST",ctx.getSharedPreferences("ghost_ui",0).getString("anim_speed",null))
  Settings.Global.putFloat(ctx.contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)
  assertEquals(AnimSpeed.FAST,MotionSettings.now.speed)
 }
}
