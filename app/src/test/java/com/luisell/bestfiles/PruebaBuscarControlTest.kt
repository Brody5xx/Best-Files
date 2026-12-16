package com.luisell.bestfiles
import org.junit.Assert.*
import org.junit.Test
class PruebaBuscarControlTest {
    @Test fun textos() {
        val xml = """<?xml version='1.0' ?><hierarchy rotation="0"><node index="0" text="Controles remotos y accesorios" content-desc="" focusable="true" focused="true" clickable="true" bounds="[100,200][900,260]" /><node text="Buscar mi control remoto" content-desc="" focusable="true" focused="false" clickable="true" bounds="[100,300][900,360]" /><node text="Reproducir sonido" focusable="true" bounds="[400,800][700,860]" /></hierarchy>"""
        val ns = FindRemote.parse(xml)
        assertEquals(3, ns.size); assertEquals(500, ns[1].x); assertEquals(330, ns[1].y); assertTrue(ns[0].focused)
        fun m(rx: Regex, t: String) = rx.containsMatchIn(FindRemote.norm(t))
        for (t in listOf("Find my remote", "Buscar mi control", "Buscar mi control remoto", "Encontrar mi control", "Find remote")) assertTrue(t, m(FindRemote.findRx, t))
        for (t in listOf("Remotes & Accessories", "Remotes &amp; Accessories", "Controles remotos y accesorios", "Control remoto y accesorios", "Mandos y accesorios")) assertTrue(t, m(FindRemote.accRx, t))
        for (t in listOf("Play sound", "Reproducir sonido", "Hacer sonar", "Emitir sonido")) assertTrue(t, m(FindRemote.playRx, t))
        for (t in listOf("Pantalla y sonido", "Sistema", "Cuentas y perfiles", "Control parental")) { assertFalse(t, m(FindRemote.findRx, t)); assertFalse(t, m(FindRemote.playRx, t)); assertFalse(t, m(FindRemote.accRx, t)) }
        println("OK reconoce los textos")
    }
}
