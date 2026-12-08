# Teldra para Android

App Android do Teldra: o disco no Telegram (formato TeleDrive) e, mais tarde,
o Google Drive, no telemóvel. Versão para PC (Windows e Linux):
https://github.com/brunoricardobento/Teldra

Derivado do [TeleDrive](https://github.com/Mahmud0808/TeleDrive) (Apache 2.0).
Ver [NOTICE](NOTICE) e [LICENSE](LICENSE). O README original está em
[README.TeleDrive.md](README.TeleDrive.md).

## Obter o APK de teste

Em cada envio para o `main`, o GitHub compila o APK: separador **Actions** →
**APK** → a última execução verde → artefacto **Teldra-android** (um .zip com o
APK universal). Instala-se ao lado do TeleDrive, sem o substituir.

## Plano

1. Ponto de partida: o TeleDrive atual com nome, ícone e identificador do Teldra.
2. Leitor de vídeo com libVLC (abre os formatos que o telemóvel não lê).
3. Leitor de música a sério: fila «A seguir», ecrã «A tocar», aleatório justo,
   listas .m3u8 no disco, retomar, letras .lrc, controlos no ecrã bloqueado e
   Android Auto, transições, temporizador, «Disponível offline», biblioteca por
   artista e álbum.
4. O disco do Telegram visível em qualquer app (DocumentsProvider).
5. Google Drive via rclone.

## Sincronizar com o TeleDrive original

    git remote add upstream https://github.com/Mahmud0808/TeleDrive
    git fetch upstream master
    git merge upstream/master
