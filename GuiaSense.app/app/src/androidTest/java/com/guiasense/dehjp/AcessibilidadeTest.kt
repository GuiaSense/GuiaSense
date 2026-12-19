package com.guiasense.dehjp

import android.os.SystemClock

import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.accessibility.AccessibilityChecks
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

/**
 * O GuiaSense é tecnologia assistiva: a própria tela precisa ser acessível
 * (TalkBack, contraste, tamanho de toque). O Accessibility Test Framework do
 * Google verifica a tela inteira a cada ação do Espresso e falha o teste se
 * encontrar um erro.
 */
@RunWith(AndroidJUnit4::class)
class AcessibilidadeTest {

    companion object {
        @BeforeClass @JvmStatic
        fun ligarVerificacoes() {
            AccessibilityChecks.enable().setRunChecksFromRootView(true)
        }
    }

    private lateinit var scenario: ActivityScenario<MainActivity>

    @Before
    fun abrirTela() {
        AppConfig.firebaseHabilitado = false
        AppConfig.bluetoothHabilitado = false
        scenario = ActivityScenario.launch(MainActivity::class.java)
        pausa()
    }

    @After
    fun fechar() = scenario.close()

    @Test
    fun telaPrincipal_semProblemasDeAcessibilidade() {
        onView(withId(R.id.rb_perto)).perform(scrollTo(), click())
        pausa()
        onView(withId(R.id.rb_medio)).perform(scrollTo(), click())
        pausa()
        onView(withId(R.id.btn_salvar)).perform(scrollTo(), click())
        pausa()
    }

    /** Pausa para acompanhar a execução: adb shell am instrument -e pausaMs 1500 … (padrão: sem pausa). */
    private fun pausa() {
        val ms = InstrumentationRegistry.getArguments().getString("pausaMs")?.toLongOrNull() ?: 0L
        if (ms > 0) SystemClock.sleep(ms)
    }
}
