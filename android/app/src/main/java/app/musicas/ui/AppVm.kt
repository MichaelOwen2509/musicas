package app.musicas.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.musicas.dados.Biblioteca
import app.musicas.dados.Musica
import app.musicas.dados.Preferencias
import app.musicas.player.Toca
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * ViewModel: guarda o estado que sobrevive quando a tela é recriada (ex.: girar o celular).
 * As telas só LEEM daqui e chamam funções; não guardam dados importantes.
 */
class AppVm(app: Application) : AndroidViewModel(app) {
    val prefs = Preferencias(app)

    private val _musicas = MutableStateFlow<List<Musica>>(emptyList())
    val musicas: StateFlow<List<Musica>> = _musicas
    private val _carregou = MutableStateFlow(false)
    val carregou: StateFlow<Boolean> = _carregou

    @Volatile var porId: Map<String, Musica> = emptyMap()
        private set

    val toca = Toca(app) { porId }

    init {
        toca.conectar()
        // Mudou a lista de pastas (adicionou/removeu) → lê tudo de novo
        viewModelScope.launch { prefs.pastas.collect { recarregar() } }
    }

    /** Lê o MediaStore de novo (chamado sempre que o app volta para a frente: pega músicas novas do Syncthing). */
    fun recarregar() {
        viewModelScope.launch {
            val lista = withContext(Dispatchers.IO) { Biblioteca.ler(getApplication(), prefs.pastas.value) }
            porId = lista.associateBy { it.id }
            _musicas.value = lista
            _carregou.value = true
        }
    }

    override fun onCleared() {
        toca.desconectar()
    }
}
