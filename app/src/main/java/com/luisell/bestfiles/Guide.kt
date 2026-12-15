package com.luisell.bestfiles

import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File

/** Guía: explica en sencillo para qué sirve cada cosa y cómo usarla, paso a paso */
class GuideScreen(a: MainActivity, private val focus: String? = null) : Screen(a) {
    override val view = FrameLayout(a)

    private class Topic(val id: String, val icon: String, val color: Int, val title: String, val what: String, val steps: List<String>, val tryIt: (() -> Unit)?)

    private fun topics(): List<Topic> = listOf(
        Topic("basic", "home", Pal.accent, L.t("Lo básico: moverte por tus archivos", "Basics: moving around your files"),
            L.t("En el inicio ves cuánto espacio tienes, tus categorías y tus carpetas. Todo lo que hay en tu teléfono está en \"Almacenamiento interno\".",
                "The home screen shows your free space, categories and folders. Everything on your phone is in \"Internal storage\"."),
            listOf(
                L.t("Toca la tarjeta de color \"Almacenamiento interno\" para ver todas tus carpetas.", "Tap the colored \"Internal storage\" card to see all your folders."),
                L.t("Toca una carpeta para entrar. Arriba aparece el camino (la ruta): toca cualquier parte para volver a esa carpeta.", "Tap a folder to open it. The path appears at the top: tap any part to jump back there."),
                L.t("Para volver atrás usa la flecha de arriba o el botón atrás del teléfono.", "To go back use the top arrow or the phone's back button."),
                L.t("El botón de cuadritos cambia entre lista y cuadrícula. El de tres puntos tiene más opciones (ordenar, ver ocultos...).", "The squares button switches list and grid. The three dots have more options (sort, show hidden...)."),
            )) { a.push(FilesScreen(a, Mode.Folder(Storage.root))) },
        Topic("cats", "grid", 0xFF22B07D.toInt(), L.t("Categorías", "Categories"),
            L.t("Juntan tus archivos por tipo, estén en la carpeta que estén. Así encuentras rápido todas tus fotos, videos o documentos.",
                "They group your files by type, wherever they are. So you quickly find all your photos, videos or documents."),
            listOf(
                L.t("En el inicio toca una categoría, por ejemplo Imágenes.", "On the home screen tap a category, for example Images."),
                L.t("Debajo de cada una ves cuántos archivos hay y cuánto espacio ocupan.", "Under each one you see how many files there are and how much space they use."),
                L.t("Dentro puedes ordenar por fecha, nombre, tamaño o tipo con el botón de rayitas.", "Inside you can sort by date, name, size or type with the lines button."),
            )) { a.push(FilesScreen(a, Mode.Category(Cat.IMAGES))) },
        Topic("select", "selall", Pal.accent, L.t("Seleccionar varios archivos", "Selecting several files"),
            L.t("Para hacer algo con un archivo (copiar, borrar, compartir...) primero hay que seleccionarlo.", "To do something with a file (copy, delete, share...) you first select it."),
            listOf(
                L.t("Mantén el dedo presionado sobre un archivo hasta que vibre. Aparece un círculo con una palomita.", "Press and hold a file until it vibrates. A circle with a check appears."),
                L.t("Toca otros archivos para agregarlos. Toca de nuevo para quitarlos.", "Tap other files to add them. Tap again to remove them."),
                L.t("Abajo sale una barra con las acciones: Copiar, Mover, Renombrar, Borrar y Más.", "A bar appears at the bottom: Copy, Move, Rename, Delete and More."),
                L.t("El botón de arriba a la derecha selecciona todo. La X cancela.", "The top right button selects all. The X cancels."),
            ), null),
        Topic("copy", "copy", 0xFF0EA5E9.toInt(), L.t("Copiar y mover", "Copy and move"),
            L.t("Copiar deja el archivo donde estaba y pone otro igual en la carpeta nueva. Mover lo cambia de lugar.", "Copy keeps the file where it was and puts a copy in the new folder. Move changes its place."),
            listOf(
                L.t("Selecciona los archivos y toca Copiar o Mover.", "Select the files and tap Copy or Move."),
                L.t("Ve a la carpeta donde los quieres poner.", "Go to the folder where you want them."),
                L.t("Abajo aparece \"Pegar aquí\". Tócalo y listo.", "\"Paste here\" appears at the bottom. Tap it and you're done."),
                L.t("Si ya existe un archivo con el mismo nombre, se le agrega (1), (2)... para no borrar nada.", "If a file with the same name exists, (1), (2)... is added so nothing is lost."),
            ), null),
        Topic("delete", "trash", Pal.danger, L.t("Borrar y la Papelera", "Deleting and the Trash"),
            L.t("Lo que borras no se pierde enseguida: va a la Papelera por 30 días por si te equivocas.", "What you delete isn't lost right away: it goes to the Trash for 30 days in case of a mistake."),
            listOf(
                L.t("Selecciona y toca Borrar. Justo después sale \"Deshacer\" por unos segundos.", "Select and tap Delete. Right after, \"Undo\" shows for a few seconds."),
                L.t("Para recuperar algo después, entra a Papelera (en Herramientas), selecciónalo y toca Restaurar.", "To get something back later, open Trash (in Tools), select it and tap Restore."),
                L.t("Si marcas \"Borrar para siempre\" no va a la papelera y no se puede recuperar.", "If you check \"Delete forever\" it skips the trash and can't be recovered."),
            )) { a.push(FilesScreen(a, Mode.TrashBin)) },
        Topic("search", "search", 0xFF64748B.toInt(), L.t("Buscar", "Search"),
            L.t("Encuentra un archivo por su nombre en todo el teléfono.", "Find a file by its name anywhere on the phone."),
            listOf(
                L.t("Toca \"Buscar archivos\" en el inicio.", "Tap \"Search files\" on the home screen."),
                L.t("Escribe parte del nombre. Los resultados salen mientras escribes.", "Type part of the name. Results appear as you type."),
                L.t("Marca \"Buscar también dentro de los documentos\" para encontrar PDF, Word, Excel o textos por una palabra que tienen adentro. Debajo ves el pedacito donde aparece.",
                    "Check \"Also search inside documents\" to find PDFs, Word, Excel or texts by a word inside them. Below you see the bit where it appears."),
                L.t("Debajo de cada resultado ves en qué carpeta está.", "Under each result you see which folder it's in."),
            )) { a.push(FilesScreen(a, Mode.Search)) },
        Topic("viewer", "image", 0xFF22B07D.toInt(), L.t("Ver fotos, videos, música y PDF", "View photos, videos, music and PDF"),
            L.t("Best Files abre estos archivos por dentro, sin otra app.", "Best Files opens these files inside, without another app."),
            listOf(
                L.t("Fotos: junta o separa dos dedos para acercar. Toca dos veces para hacer zoom. Desliza a los lados para la siguiente.", "Photos: pinch to zoom. Double tap to zoom. Swipe sideways for the next one."),
                L.t("Música: tiene botones de anterior, pausa y siguiente, y una barra para adelantar.", "Music: has previous, pause and next, and a bar to skip ahead."),
                L.t("PDF: baja con el dedo. Abajo ves en qué página vas.", "PDF: scroll down. The page number shows at the bottom."),
                L.t("Arriba hay botones para compartir, abrir con otra app y ver detalles.", "At the top there are buttons to share, open with another app and see details."),
            ), null),
        Topic("docs", "book", 0xFF3D7BFF.toInt(), L.t("Leer Word, Excel y libros", "Read Word, Excel and books"),
            L.t("Abre documentos de Word, hojas de Excel, presentaciones y libros EPUB dentro de la app, sin instalar nada más.",
                "Open Word documents, Excel sheets, presentations and EPUB books inside the app, without installing anything else."),
            listOf(
                L.t("Toca un archivo .docx, .xlsx, .pptx o .epub y se abre aquí mismo.", "Tap a .docx, .xlsx, .pptx or .epub file and it opens right here."),
                L.t("Con el botón Aa arriba cambias el tamaño de la letra.", "With the Aa button at the top you change the text size."),
                L.t("En Excel, las pestañas de arriba cambian de hoja. Desliza para ver más columnas.", "In Excel, the tabs at the top switch sheets. Swipe to see more columns."),
                L.t("En los libros, la app recuerda dónde te quedaste leyendo.", "In books, the app remembers where you stopped reading."),
                L.t("Para editarlos, toca el botón de abrir con otra app.", "To edit them, tap the open-with button."),
            )) { a.push(FilesScreen(a, Mode.Category(Cat.DOCS))) },
        Topic("zip", "zip", 0xFFF97316.toInt(), L.t("Comprimir y extraer ZIP", "Compress and extract ZIP"),
            L.t("Un ZIP mete muchos archivos en uno solo, más fácil de enviar y a veces más pequeño. Best Files también abre RAR, 7z, TAR y GZ.", "A ZIP puts many files into one, easier to send and sometimes smaller. Best Files also opens RAR, 7z, TAR and GZ."),
            listOf(
                L.t("Para crear: selecciona archivos o carpetas, toca Más > Comprimir (ZIP) y ponle nombre.", "To create: select files or folders, tap More > Compress (ZIP) and name it."),
                L.t("Para abrir: toca el archivo (.zip, .rar, .7z...) y elige \"Extraer aquí\". Se crea una carpeta con todo adentro.", "To open: tap the file (.zip, .rar, .7z...) and choose \"Extract here\". A folder is created with everything inside."),
            ), null),
        Topic("favs", "star", 0xFFF5A524.toInt(), L.t("Favoritos", "Favorites"),
            L.t("Pon las carpetas que más usas en el inicio para entrar con un toque.", "Put the folders you use most on the home screen to open them with one tap."),
            listOf(
                L.t("Entra a la carpeta, toca los tres puntos de arriba y elige \"Agregar a favoritos\".", "Open the folder, tap the three dots at the top and choose \"Add to favorites\"."),
                L.t("Aparece en el inicio, en la sección Favoritos.", "It shows on the home screen, under Favorites."),
                L.t("Para quitarla, mantenla presionada en el inicio.", "To remove it, press and hold it on the home screen."),
            ), null),
        Topic("apps", "apps", 0xFF64748B.toInt(), L.t("Apps", "Apps"),
            L.t("Muestra las apps instaladas. Sirve para guardar una copia del instalador (APK), compartir una app o desinstalarla.",
                "Shows installed apps. Use it to save a copy of the installer (APK), share an app or uninstall it."),
            listOf(
                L.t("En Categorías toca Apps.", "In Categories tap Apps."),
                L.t("Toca una app para ver las opciones.", "Tap an app to see the options."),
                L.t("\"Copia de seguridad\" guarda el APK en la carpeta Best Files/Apps. Con ese archivo puedes volver a instalarla.", "\"Back up\" saves the APK in Best Files/Apps. With that file you can install it again."),
                L.t("\"Compartir APK\" la envía a otra persona por WhatsApp, Bluetooth, etc.", "\"Share APK\" sends it to someone by WhatsApp, Bluetooth, etc."),
            )) { a.push(AppsScreen(a)) },
        Topic("lock", "lock", 0xFF10B981.toInt(), L.t("Cifrar con contraseña", "Encrypt with password"),
            L.t("Protege archivos privados. Quedan como un archivo con candado que nadie puede abrir sin tu contraseña.", "Protects private files. They become a locked file nobody can open without your password."),
            listOf(
                L.t("Selecciona archivos y toca Más > Cifrar con contraseña.", "Select files and tap More > Encrypt with password."),
                L.t("Escribe la contraseña dos veces. ¡No la olvides! Sin ella no hay forma de abrirlos.", "Type the password twice. Don't forget it! Without it there's no way to open them."),
                L.t("Para abrirlos, toca el archivo con candado y escribe la contraseña.", "To open them, tap the locked file and type the password."),
                L.t("En Herramientas > Cifrados ves todos tus archivos protegidos.", "In Tools > Encrypted you see all your protected files."),
            )) { a.push(FilesScreen(a, Mode.Finder(Find.LOCKED))) },
        Topic("tools", "chart", 0xFFF97316.toInt(), L.t("Recientes, Archivos grandes y Ocultos", "Recent, Large files and Hidden"),
            L.t("Herramientas para encontrar cosas y liberar espacio.", "Tools to find things and free up space."),
            listOf(
                L.t("Recientes: lo último que guardaste o descargaste.", "Recent: the latest things you saved or downloaded."),
                L.t("Archivos grandes: los que ocupan más de 10 MB, del más grande al más pequeño. Ideal para liberar espacio.", "Large files: those over 10 MB, biggest first. Great to free up space."),
                L.t("Ocultos: fotos y videos que están en carpetas ocultas (que la galería no muestra).", "Hidden: photos and videos in hidden folders (the gallery doesn't show them)."),
            )) { a.push(FilesScreen(a, Mode.Finder(Find.LARGE))) },
        Topic("download", "clouddl", 0xFF3D7BFF.toInt(), L.t("Descargar desde un enlace", "Download from a link"),
            L.t("Baja un archivo de internet si tienes su enlace (link).", "Downloads a file from the internet if you have its link."),
            listOf(
                L.t("Copia el enlace del archivo.", "Copy the file link."),
                L.t("En Herramientas toca Descargar. El enlace se pega solo.", "In Tools tap Download. The link pastes itself."),
                L.t("Toca Descargar. Verás el progreso en las notificaciones y queda en Descargas.", "Tap Download. You'll see progress in notifications and it goes to Downloads."),
            ), null),
        Topic("pc", "pc", 0xFF3D7BFF.toInt(), L.t("Acceso desde PC", "PC access"),
            L.t("Ve y pasa archivos entre tu teléfono y una computadora por Wi-Fi, sin cable y sin instalar nada en la computadora.",
                "Browse and move files between your phone and a computer over Wi-Fi, without a cable or installing anything on the computer."),
            listOf(
                L.t("El teléfono y la computadora deben estar en el mismo Wi-Fi.", "The phone and computer must be on the same Wi-Fi."),
                L.t("En Conectar toca \"Acceso desde PC\". Aparece una dirección como http://192.168.1.5:8080/?k=abc123", "In Connect tap \"PC access\". An address like http://192.168.1.5:8080/?k=abc123 appears."),
                L.t("En la computadora abre Chrome o Edge y escribe esa dirección completa.", "On the computer open Chrome or Edge and type that full address."),
                L.t("Desde ahí puedes bajar archivos, subir archivos y descargar carpetas enteras en ZIP.", "From there you can download files, upload files and download whole folders as ZIP."),
                L.t("Deja la pantalla abierta mientras lo usas. Al salir se apaga solo.", "Keep the screen open while using it. It turns off when you leave."),
            )) { a.push(RemoteScreen(a)) },
        Topic("tv", "tv", 0xFF8B5CF6.toInt(), L.t("Conectar a la TV", "Connect to TV"),
            L.t("Muestra tus fotos, videos y música en la televisión, sin cables. Funciona con la mayoría de Smart TV (Samsung, LG, Sony, Android TV...).",
                "Shows your photos, videos and music on the TV, without cables. Works with most Smart TVs (Samsung, LG, Sony, Android TV...)."),
            listOf(
                L.t("Enciende la TV y asegúrate de que esté en el mismo Wi-Fi que el teléfono.", "Turn on the TV and make sure it's on the same Wi-Fi as the phone."),
                L.t("Abre una foto, video o canción en Best Files y toca el botón de la TV arriba.", "Open a photo, video or song in Best Files and tap the TV button at the top."),
                L.t("Espera unos segundos a que aparezca tu TV en la lista y tócala.", "Wait a few seconds for your TV to appear in the list and tap it."),
                L.t("Sale una ventanita con Pausa y Detener. Deja Best Files abierto mientras ves.", "A small window with Pause and Stop appears. Keep Best Files open while watching."),
                L.t("Si la TV no aparece: en sus ajustes busca \"DLNA\", \"compartir contenido\" o \"AllShare\" y actívalo.", "If the TV doesn't appear: in its settings look for \"DLNA\", \"media sharing\" or \"AllShare\" and turn it on."),
            )) { a.push(FilesScreen(a, Mode.Category(Cat.VIDEOS))) },
        Topic("tvctl", "remote", 0xFFF97316.toInt(), L.t("Control de TV (Android TV, Google TV, Fire TV)", "TV control (Android TV, Google TV, Fire TV)"),
            L.t("Controla tu TV desde el teléfono por Wi-Fi, sin instalar nada en la TV: control remoto, instalar APK, pasar y sacar archivos, manejar apps, capturas, grabar y ver la pantalla.",
                "Control your TV from the phone over Wi-Fi without installing anything on the TV: remote, install APKs, move files, manage apps, screenshots, record and view the screen."),
            listOf(
                L.t("PRIMERO, en la TV activa las opciones de desarrollador (solo una vez):", "FIRST, turn on developer options on the TV (only once):"),
                L.t("Fire TV / Fire Stick: Ajustes > Mi Fire TV > Acerca de > toca 7 veces el nombre del dispositivo. Luego Mi Fire TV > Opciones de desarrollador > Depuración ADB: Activado.",
                    "Fire TV / Fire Stick: Settings > My Fire TV > About > press the device name 7 times. Then My Fire TV > Developer options > ADB debugging: ON."),
                L.t("Android TV / Google TV: Ajustes > Sistema > Acerca de > toca 7 veces \"Compilación\" (Build). Luego Sistema > Opciones de desarrollador > Depuración USB: Activada.",
                    "Android TV / Google TV: Settings > System > About > press \"Build\" 7 times. Then System > Developer options > USB debugging: ON."),
                L.t("En Best Files ve a Conectar > Control de TV. Tu TV aparece sola en \"En esta red\" (o usa Agregar por IP).", "In Best Files go to Connect > TV control. Your TV appears in \"On this network\" (or use Add by IP)."),
                L.t("Tócala. En la TV sale \"¿Permitir la depuración?\": marca \"Permitir siempre\" y acepta. Listo, ya está conectada.", "Tap it. The TV shows \"Allow debugging?\": check \"Always allow\" and accept. Done, it's connected."),
                L.t("Control remoto: flechas, OK, atrás, inicio, volumen y un cuadro para escribir en la TV.", "Remote: arrows, OK, back, home, volume and a box to type on the TV."),
                L.t("Instalar APK: elige uno o varios (APK, APKS o XAPK). También puedes seleccionar APKs en Best Files y tocar Más > Instalar en la TV.", "Install APK: pick one or many (APK, APKS or XAPK). You can also select APKs in Best Files and tap More > Install on TV."),
                L.t("Archivos de la TV: ves las carpetas de la TV; puedes sacar archivos al teléfono, subir, renombrar y borrar.", "TV files: browse the TV's folders; extract files to the phone, upload, rename and delete."),
                L.t("Apps de la TV: abrir, forzar detención, borrar datos, deshabilitar, permisos, sacar el APK y desinstalar.", "TV apps: open, force stop, clear data, disable, permissions, extract the APK and uninstall."),
                L.t("Captura y Grabar pantalla (sin audio, máximo 3 min).", "Screenshot and Record screen (no audio, up to 3 min)."),
                L.t("En el Control remoto, arriba, tienes los íconos de tus apps: toca uno para abrirla en la TV.", "In the Remote, at the top, you have your apps' icons: tap one to open it on the TV."),
                L.t("Panel táctil: en el control cambia de Botones a Panel táctil. Desliza el dedo para moverte, toca para OK y mantén para Atrás.", "Touchpad: in the remote switch from Buttons to Touchpad. Swipe to move, tap for OK and hold for Back."),
                L.t("Teclado en vivo: lo que escribes en el cuadro de abajo aparece en la TV al momento. La palomita es Enter.", "Live keyboard: what you type in the box at the bottom appears on the TV right away. The check is Enter."),
                L.t("La TV se queda conectada aunque salgas de la app. En la notificación tienes volumen, pausa, OK y Detener.", "The TV stays connected even if you leave the app. The notification has volume, pause, OK and Stop."),
                L.t("Varias TVs: toca el nombre de la TV arriba en el control para cambiar a otra TV guardada.", "Several TVs: tap the TV name at the top of the remote to switch to another saved TV."),
                L.t("Limpiar la TV: borra el caché de todas las apps para que vaya más rápida. No borra tus cuentas.", "Clean the TV: clears the cache of all apps so it's faster. Your accounts are kept."),
                L.t("Copia de apps: guarda los APK de todas las apps de la TV en el teléfono (Best Files/TV Apps). Si reseteas la TV, usa Restaurar una copia para volver a instalarlas todas.",
                    "Apps backup: saves the APKs of all TV apps to the phone (Best Files/TV Apps). If you reset the TV, use Restore a backup to reinstall them all."),
                L.t("Ver pantalla: ves la TV en vivo en el teléfono. Toca la imagen para tocar la TV y desliza para deslizar.", "View screen: see the TV live on the phone. Tap the image to tap the TV and swipe to swipe."),
                L.t("Google TV nueva (Android 11+): si no aparece en la lista, usa \"Emparejar con código\": en la TV ve a Opciones de desarrollador > Depuración inalámbrica > Vincular con código, y escribe la IP:puerto y el código en Best Files.",
                    "Newer Google TV (Android 11+): if it's not on the list, use \"Pair with code\": on the TV go to Developer options > Wireless debugging > Pair with code, and type the IP:port and code in Best Files."),
                L.t("Modo Ratón: aparece una flechita en la TV que mueves con el dedo y sirve en cualquier app. La primera vez la app instala un ayudante pequeño en la TV, solo.", "Mouse mode: an arrow appears on the TV that you move with your finger and works in any app. The first time the app installs a small helper on the TV by itself."),
                L.t("TV Samsung y barra de sonido: en Control de TV toca Agregar TV Samsung y acepta en la TV con su control. Desde ahí la prendes, apagas, cambias de HDMI y subes el volumen de la barra.", "Samsung TV and soundbar: in TV control tap Add Samsung TV and accept on the TV with its remote. From there you power it on/off, switch HDMI and change the soundbar volume."),
                L.t("Barra de sonido separada de la TV: en Control de TV toca Agregar barra de sonido. Si no aparece, en SmartThings activa Control por IP en la barra.", "Soundbar separate from the TV: in TV control tap Add soundbar. If it doesn't show up, turn on IP control for the soundbar in SmartThings."),
                L.t("Escenas: toca + Escena y elige qué hacer de un toque (prender la TV, cambiar a HDMI, prender la barra, abrir una app). Mantén presionada una escena para editarla.", "Scenes: tap + Scene and choose what to do in one tap (turn on the TV, switch HDMI, turn on the soundbar, open an app). Press and hold a scene to edit it."),
                L.t("Voz: toca el micrófono y di por ejemplo: sube el volumen 5, abre YouTube, busca recetas en YouTube, HDMI 2, apaga todo, o el nombre de una escena.", "Voice: tap the microphone and say for example: volume up 5, open YouTube, search recipes on YouTube, HDMI 2, turn off everything, or a scene name."),
                L.t("En el control, los botones de volumen del teléfono suben y bajan el volumen de la TV o la barra.", "In the remote, your phone's volume buttons change the TV or soundbar volume."),
                L.t("Temporizador y horarios: toca el reloj arriba en el control. \"Para dormir\" apaga todo en el tiempo que elijas. En Horarios puedes prender todo a una hora, por ejemplo a las 7 AM con tu escena de noticias.", "Timer and schedules: tap the clock at the top of the remote. \"Sleep timer\" turns everything off after the time you choose. In Schedules you can turn everything on at a time, e.g. 7 AM with your news scene."),
                L.t("Modo noche: de 9 PM a 7 AM el control se pone oscuro y baja el brillo. Toca la luna arriba para cambiarlo.", "Night mode: from 9 PM to 7 AM the remote goes dark and dims the screen. Tap the moon at the top to change it."),
                L.t("¿Perdiste el control de la TV? En Control de TV toca \"¿Dónde está el control?\" o di por voz \"dónde está el control\". Si tu TV lo permite, el control suena y prende su luz.", "Lost the TV remote? In TV control tap \"Where's the remote?\" or say \"where's the remote\". If your TV supports it, the remote beeps and lights up."),
            )) { a.push(TvScreen(a)) },
        Topic("cleaner", "broom", 0xFF22B07D.toInt(), L.t("Limpiador", "Cleaner"),
            L.t("Con un solo toque junta todo lo que se puede borrar para liberar espacio: basura, APKs que ya instalaste, copias repetidas, descargas viejas y carpetas vacías.",
                "In one tap it gathers everything you can delete to free space: junk, APKs already installed, duplicate copies, old downloads and empty folders."),
            listOf(
                L.t("En Herramientas toca Limpiador y espera a que termine de revisar.", "In Tools tap Cleaner and wait for it to finish checking."),
                L.t("En el círculo ves cuánto espacio puedes liberar.", "The circle shows how much space you can free."),
                L.t("Marca o desmarca los grupos. Toca un grupo para ver los archivos uno por uno.", "Check or uncheck the groups. Tap a group to see the files one by one."),
                L.t("Toca \"Limpiar\". Las copias, APKs y descargas van a la Papelera por si acaso.", "Tap \"Clean\". Copies, APKs and downloads go to the Trash just in case."),
            )) { a.push(CleanerScreen(a)) },
        Topic("scanner", "scan", 0xFFEF4444.toInt(), L.t("Escanear documentos", "Scan documents"),
            L.t("Convierte papeles (recibos, contratos, notas) en un PDF limpio con la cámara. Encuentra los bordes y endereza la hoja solo.",
                "Turns papers (receipts, contracts, notes) into a clean PDF with the camera. It finds the edges and straightens the page by itself."),
            listOf(
                L.t("En Herramientas toca Escanear.", "In Tools tap Scan."),
                L.t("Apunta la cámara a la hoja. Se toma la foto sola o con el botón.", "Point the camera at the page. It shoots by itself or with the button."),
                L.t("Puedes agregar más páginas, recortar, girar y ponerle filtro.", "You can add more pages, crop, rotate and add a filter."),
                L.t("Toca Guardar y ponle nombre. Queda en Documents > Escaneos.", "Tap Save and name it. It goes to Documents > Escaneos."),
            )) { a.scanDoc() },
        Topic("tabs", "tabs", 0xFF14B8A6.toInt(), L.t("Pestañas", "Tabs"),
            L.t("Abre varias carpetas a la vez, como pestañas del navegador, y cambia entre ellas con un toque.", "Open several folders at once, like browser tabs, and switch with one tap."),
            listOf(
                L.t("Toca la tarjeta de Almacenamiento interno en el inicio. Arriba ves las pestañas.", "Tap the Internal storage card on the home screen. Tabs show at the top."),
                L.t("Toca + para abrir otra pestaña. Toca una pestaña para cambiar a ella.", "Tap + to open another tab. Tap a tab to switch to it."),
                L.t("Para abrir una carpeta en pestaña nueva: mantenla presionada y toca Más > Abrir en pestaña nueva.", "To open a folder in a new tab: long-press it and tap More > Open in new tab."),
                L.t("La X de la pestaña la cierra.", "The tab's X closes it."),
            )) { a.push(TabsScreen(a, Storage.root)) },
        Topic("phone2phone", "phone", 0xFF22B07D.toInt(), L.t("Pasar archivos a otro teléfono", "Send files to another phone"),
            L.t("Pasa fotos, videos o lo que sea a otro teléfono (Android o iPhone) por Wi-Fi, rápido y sin gastar internet. El otro no necesita instalar nada.",
                "Send photos, videos or anything to another phone (Android or iPhone) over Wi-Fi, fast and without using internet. The other one doesn't need to install anything."),
            listOf(
                L.t("Los dos teléfonos en el mismo Wi-Fi. Si no hay, activa el Punto de acceso (hotspot) en uno y conecta el otro.", "Both phones on the same Wi-Fi. If there's none, turn on the Hotspot on one and connect the other."),
                L.t("Para enviar: selecciona archivos y toca Más > Enviar a otro teléfono. Sale un código QR.", "To send: select files and tap More > Send to another phone. A QR code appears."),
                L.t("En el otro teléfono abre la cámara, apunta al código y toca el enlace. Toca Descargar.", "On the other phone open the camera, point at the code and tap the link. Tap Download."),
                L.t("Para recibir: Conectar > Pasar a otro teléfono > Recibir. El otro escanea el código, elige los archivos y toca Enviar.", "To receive: Connect > Send to another phone > Receive. The other one scans the code, picks the files and taps Send."),
            )) { a.push(ShareScreen(a, null)) },
        Topic("gallery", "gallery", 0xFF22B07D.toInt(), L.t("Galería de fotos", "Photo gallery"),
            L.t("Todas tus fotos y videos ordenados por fecha (Hoy, Ayer...) y por álbumes (cada carpeta), como Google Fotos.", "All your photos and videos sorted by date (Today, Yesterday...) and by albums (each folder), like Google Photos."),
            listOf(
                L.t("En Categorías toca Imágenes.", "In Categories tap Images."),
                L.t("Arriba cambia entre Fotos y Álbumes.", "At the top switch between Photos and Albums."),
                L.t("Junta o separa dos dedos sobre las fotos para verlas más grandes o más pequeñas.", "Pinch on the photos to make them bigger or smaller."),
                L.t("Toca una foto para verla. Mantenla presionada para compartir, ver en la TV, guardar en la bóveda o borrar.", "Tap a photo to see it. Long-press it to share, show on TV, move to the vault or delete."),
            )) { a.push(GalleryScreen(a)) },
        Topic("music", "audio", 0xFF9B5CF6.toInt(), L.t("Reproductor de música", "Music player"),
            L.t("Escucha tu música con la pantalla apagada. Se controla desde la notificación, la pantalla de bloqueo y los audífonos.", "Listen to your music with the screen off. Control it from the notification, lock screen and headphones."),
            listOf(
                L.t("En Categorías toca Audio. Arriba: Canciones, Álbumes, Artistas y Listas.", "In Categories tap Audio. At the top: Songs, Albums, Artists and Playlists."),
                L.t("Toca una canción para escucharla. El botón de flechas cruzadas pone todo en aleatorio.", "Tap a song to play it. The crossed arrows button shuffles everything."),
                L.t("Para crear una lista: mantén presionada una canción > Agregar a una lista > Lista nueva.", "To make a playlist: long-press a song > Add to playlist > New playlist."),
                L.t("Abajo sale una barrita con la canción que suena. Tócala para ver el reproductor grande.", "A small bar at the bottom shows what's playing. Tap it for the big player."),
            )) { a.push(MusicScreen(a)) },
        Topic("mediatools", "shrink", 0xFFF97316.toInt(), L.t("Reducir fotos y videos, Fotos a PDF", "Reduce photos and videos, Photos to PDF"),
            L.t("Haz que las fotos y videos pesen mucho menos para enviarlos o ahorrar espacio, y une varias fotos en un PDF.", "Make photos and videos much lighter to send them or save space, and join several photos into one PDF."),
            listOf(
                L.t("Selecciona fotos o videos y toca Más > Reducir tamaño. Se crea una copia más liviana (o marca reemplazar los originales).", "Select photos or videos and tap More > Reduce size. A lighter copy is made (or check replace originals)."),
                L.t("Las fotos quedan de máximo 2048 px y los videos en 720p.", "Photos become max 2048 px and videos 720p."),
                L.t("Para el PDF: selecciona las fotos (en orden de nombre) y toca Más > Crear PDF con las fotos.", "For the PDF: select the photos (in name order) and tap More > Make PDF from photos."),
            ), null),
        Topic("ai", "spark", 0xFF8B5CF6.toInt(), L.t("IA para archivos", "AI for files"),
            L.t("La IA gratis lee tus documentos, PDF, fotos con texto, Word, Excel o PowerPoint y te los resume, explica, traduce o responde preguntas.", "The free AI reads your documents, PDFs, photos with text, Word, Excel or PowerPoint and summarizes, explains, translates or answers questions."),
            listOf(
                L.t("Selecciona un archivo y toca Más > Preguntar a la IA.", "Select a file and tap More > Ask the AI."),
                L.t("Espera a que lea el archivo (en PDF y fotos lee las letras).", "Wait while it reads the file (in PDFs and photos it reads the letters)."),
                L.t("Toca un botón: Resumir, Explicar fácil, Puntos clave, Traducir... o escribe tu propia pregunta abajo.", "Tap a button: Summarize, Explain simply, Key points, Translate... or type your own question below."),
                L.t("Debajo de cada respuesta puedes copiarla, compartirla o guardarla como .txt.", "Under each answer you can copy, share or save it as .txt."),
                L.t("Solo se manda el texto del archivo cuando tú tocas un botón. Necesita internet.", "The file text is only sent when you tap a button. It needs internet."),
            ), null),
        Topic("tags", "tag", 0xFFF5B400.toInt(), L.t("Etiquetas de color y notas", "Color tags and notes"),
            L.t("Marca carpetas y archivos importantes con un color y escríbeles una nota para acordarte de qué son.", "Mark important folders and files with a color and write a note to remember what they are."),
            listOf(
                L.t("Mantén presionada una carpeta o archivo y toca Más > Etiqueta y nota.", "Long-press a folder or file and tap More > Tag and note."),
                L.t("Elige un color y, si quieres, escribe una nota. Toca Guardar.", "Pick a color and, if you want, write a note. Tap Save."),
                L.t("En la lista sale un puntito de color al lado del nombre y la nota debajo.", "A colored dot shows next to the name and the note below."),
                L.t("En Herramientas > Etiquetas ves todo lo que marcaste, ordenado por color.", "In Tools > Tags you see everything you marked, sorted by color."),
            ), null),
        Topic("rename", "edit", 0xFF64748B.toInt(), L.t("Renombrar varios a la vez", "Batch rename"),
            L.t("Cambia el nombre de muchos archivos de una vez, por ejemplo \"Viaje 01, Viaje 02...\".", "Rename many files at once, for example \"Trip 01, Trip 02...\"."),
            listOf(
                L.t("Selecciona varios archivos y toca Renombrar.", "Select several files and tap Rename."),
                L.t("Numerar: escribe un nombre base y se numeran solos.", "Number: type a base name and they're numbered."),
                L.t("Reemplazar: cambia una palabra por otra en todos los nombres.", "Replace: change a word for another in all names."),
                L.t("Agregar: pone algo al inicio o al final del nombre.", "Add: put something at the start or end of the name."),
                L.t("Abajo ves cómo quedarán antes de aceptar.", "Below you see how they'll look before accepting."),
            ), null),
        Topic("zipview", "zip", 0xFFF97316.toInt(), L.t("Ver dentro de un ZIP", "View inside a ZIP"),
            L.t("Mira lo que tiene un ZIP y abre solo lo que necesitas, sin extraer todo.", "See what's inside a ZIP and open only what you need, without extracting everything."),
            listOf(
                L.t("Toca el archivo .zip y elige Ver contenido.", "Tap the .zip file and choose View contents."),
                L.t("Entra a las carpetas y toca un archivo para abrirlo.", "Open folders and tap a file to open it."),
                L.t("Para sacar solo algunos: mantenlos presionados y toca Extraer. El botón de arriba extrae todo.", "To extract only some: long-press them and tap Extract. The top button extracts everything."),
            ), null),
        Topic("clean", "copies", 0xFFEC4899.toInt(), L.t("Duplicados y Carpetas vacías", "Duplicates and Empty folders"),
            L.t("Te ayudan a liberar espacio: encuentran archivos repetidos (la misma foto guardada 2 veces, por ejemplo) y carpetas que no tienen nada.",
                "They help free up space: they find repeated files (the same photo saved twice, for example) and folders with nothing in them."),
            listOf(
                L.t("En Herramientas toca Duplicados. Tarda un poco porque revisa todo el teléfono.", "In Tools tap Duplicates. It takes a moment because it checks the whole phone."),
                L.t("Los archivos iguales salen juntos con el mismo número de grupo.", "Identical files show together with the same group number."),
                L.t("Toca los tres puntos > \"Seleccionar las copias\". Se marcan todas menos la original (la más vieja).", "Tap the three dots > \"Select copies\". All but the original (the oldest) get selected."),
                L.t("Toca Borrar. Van a la papelera, así que puedes recuperarlas si te equivocas.", "Tap Delete. They go to the trash, so you can get them back if you make a mistake."),
                L.t("Carpetas vacías funciona igual: selecciónalas y bórralas.", "Empty folders works the same: select them and delete them."),
            )) { a.push(FilesScreen(a, Mode.Finder(Find.DUPES))) },
        Topic("space", "chart", 0xFF0EA5E9.toInt(), L.t("Analizar espacio", "Storage analyzer"),
            L.t("Te muestra qué ocupa más espacio en tu teléfono, para saber qué borrar cuando se llena.", "Shows what takes the most space on your phone, so you know what to delete when it's full."),
            listOf(
                L.t("En Herramientas toca Espacio.", "In Tools tap Space."),
                L.t("Arriba ves un gráfico de colores: cuánto ocupan fotos, videos, música, apps y lo demás.", "At the top a colored chart shows how much photos, videos, music, apps and the rest use."),
                L.t("Abajo están las carpetas de la más grande a la más pequeña. Toca una para ver qué tiene adentro.", "Below are the folders from biggest to smallest. Tap one to see inside."),
                L.t("El botón de carpeta de arriba abre esa carpeta normal para borrar o mover cosas.", "The folder button at the top opens that folder normally to delete or move things."),
            )) { a.push(AnalyzerScreen(a, Storage.root)) },
        Topic("vault", "finger", 0xFF8B5CF6.toInt(), L.t("Bóveda (carpeta secreta)", "Vault (secret folder)"),
            L.t("Un lugar con PIN (o huella) para guardar fotos, videos y documentos privados. No aparecen en la galería, ni en las categorías, ni en las búsquedas.",
                "A place with a PIN (or fingerprint) for private photos, videos and documents. They don't show in the gallery, categories or searches."),
            listOf(
                L.t("La primera vez que tocas Bóveda, creas un PIN de 4 a 8 números.", "The first time you tap Vault, you create a 4 to 8 digit PIN."),
                L.t("Para guardar algo: selecciónalo en cualquier carpeta y toca Más > Mover a la bóveda.", "To keep something: select it in any folder and tap More > Move to vault."),
                L.t("Para sacarlo: dentro de la bóveda selecciónalo y toca Más > Sacar a Descargas (o usa Mover).", "To take it out: inside the vault select it and tap More > Move out to Downloads (or use Move)."),
                L.t("La bóveda se cierra sola cuando sales de la app o apagas la pantalla.", "The vault locks itself when you leave the app or turn off the screen."),
                L.t("Ojo: si desinstalas la app, los archivos siguen en el teléfono, pero no los borres sin sacarlos antes.", "Note: if you uninstall the app the files stay on the phone, but move them out before deleting anything."),
            )) { Vault.open(a) },
        Topic("editor", "text", 0xFF64748B.toInt(), L.t("Editor de texto", "Text editor"),
            L.t("Escribe o corrige archivos de texto (.txt, notas, listas) dentro de la app.", "Write or fix text files (.txt, notes, lists) inside the app."),
            listOf(
                L.t("Abre un archivo de texto y toca el lápiz de arriba.", "Open a text file and tap the pencil at the top."),
                L.t("Escribe lo que quieras. Para guardar toca la palomita de arriba.", "Type what you want. To save tap the check mark at the top."),
                L.t("Si sales sin guardar, la app te pregunta si quieres guardar.", "If you leave without saving, the app asks if you want to save."),
                L.t("Para crear uno nuevo: dentro de una carpeta toca los tres puntos > Archivo de texto nuevo.", "To create a new one: inside a folder tap the three dots > New text file."),
            ), null),
        Topic("dualpane", "dual", 0xFF14B8A6.toInt(), L.t("Doble panel", "Dual pane"),
            L.t("Ves dos carpetas a la vez, una arriba y otra abajo. Es la forma más rápida de pasar archivos de un lugar a otro.", "You see two folders at once, one on top and one below. It's the fastest way to move files between places."),
            listOf(
                L.t("En Herramientas toca Doble panel (o en una carpeta: tres puntos > Doble panel).", "In Tools tap Dual pane (or in a folder: three dots > Dual pane)."),
                L.t("El panel que estás usando tiene una línea de color arriba.", "The panel you're using has a colored line on top."),
                L.t("En un panel abre la carpeta de origen y en el otro la de destino.", "Open the source folder in one panel and the destination in the other."),
                L.t("Selecciona archivos y toca \"Copiar allá\" o \"Mover allá\". Se pasan directo al otro panel.", "Select files and tap \"Copy over\" or \"Move over\". They go straight to the other panel."),
            )) { a.push(DualScreen(a, Storage.root, Storage.root)) },
        Topic("bt", "bluetooth", 0xFF0EA5E9.toInt(), "Bluetooth",
            L.t("Envía archivos a otro teléfono cercano sin internet.", "Send files to a nearby phone without internet."),
            listOf(
                L.t("Selecciona los archivos y toca Más > Enviar por Bluetooth.", "Select the files and tap More > Send via Bluetooth."),
                L.t("Elige el otro teléfono de la lista. El otro debe tener el Bluetooth encendido y aceptar.", "Pick the other phone from the list. It must have Bluetooth on and accept."),
            ), null),
        Topic("net", "lan", 0xFF3D7BFF.toInt(), L.t("Red: LAN, FTP y WebDAV", "Network: LAN, FTP and WebDAV"),
            L.t("Abre archivos que están en otro equipo como si estuvieran en tu teléfono.", "Open files stored on another device as if they were on your phone."),
            listOf(
                L.t("LAN: para carpetas compartidas de una PC (Windows o Mac) o de un disco de red en tu casa o trabajo. Necesitas la IP de la PC (ej. 192.168.1.20) y su usuario y contraseña.",
                    "LAN: for shared folders on a PC (Windows or Mac) or a network drive. You need the PC's IP (e.g. 192.168.1.20) and its user and password."),
                L.t("FTP: para servidores FTP (por ejemplo cámaras, grabadores o servidores web). Necesitas la dirección, usuario y contraseña.",
                    "FTP: for FTP servers (for example cameras, recorders or web servers). You need the address, user and password."),
                L.t("WebDAV: para nubes como Nextcloud, Koofr o pCloud, y discos NAS. Pega la dirección WebDAV que te da tu servicio.",
                    "WebDAV: for clouds like Nextcloud, Koofr or pCloud, and NAS drives. Paste the WebDAV address your service gives you."),
                L.t("En Conectar > Red toca el tipo, llena los datos y Guardar. La conexión queda guardada para la próxima vez.", "In Connect > Network tap the type, fill in the details and Save. It stays saved for next time."),
                L.t("Dentro puedes abrir, descargar, renombrar y borrar. Para subir: toca el botón azul, o copia archivos en Best Files y toca \"Subir aquí\".",
                    "Inside you can open, download, rename and delete. To upload: tap the blue button, or copy files in Best Files and tap \"Upload here\"."),
            )) { a.push(NetScreen(a)) },
        Topic("settings", "settings", 0xFF8B5CF6.toInt(), L.t("Ajustes", "Settings"),
            L.t("Cambia cómo se ve la app.", "Change how the app looks."),
            listOf(
                L.t("Apariencia: claro, oscuro o igual que el teléfono.", "Appearance: light, dark or same as the phone."),
                L.t("Color: elige el color principal de la app.", "Color: choose the app's main color."),
                L.t("Idioma: español o inglés.", "Language: Spanish or English."),
                L.t("Archivos ocultos: los que empiezan con un punto. Normalmente no hace falta verlos.", "Hidden files: those starting with a dot. Usually you don't need to see them."),
                L.t("Proteger Best Files: la app pide el PIN o la huella cada vez que la abres (usa el mismo PIN de la Bóveda).", "Protect Best Files: the app asks for the PIN or fingerprint every time you open it (same PIN as the Vault)."),
            )) { a.push(SettingsScreen(a)) },
    )

    init {
        view.setBackgroundColor(Pal.bg)
        val outer = a.vbox()
        val bar = a.hbox().apply { setPadding(6.dp, 6.dp, 6.dp, 6.dp); minimumHeight = 60.dp }
        bar.addView(a.iconBtn("back") { a.onBackPressed() })
        bar.addView(a.label(L.t("Guía", "Guide"), 20f, Pal.text, true), lp(0, WRAP, 1f).m(l = 4.dp))
        outer.addView(bar, lp(MATCH, WRAP))
        val col = a.vbox().apply { setPadding(16.dp, 0, 16.dp, 30.dp) }
        val sv = ScrollView(a).apply { addView(col) }
        outer.addView(sv, lp(MATCH, 0, 1f))
        view.addView(outer, FrameLayout.LayoutParams(MATCH, MATCH))

        val intro = a.label(L.t("Toca un tema para ver para qué sirve y cómo usarlo paso a paso. Con \"Probar ahora\" vas directo a esa parte de la app.",
            "Tap a topic to see what it's for and how to use it step by step. \"Try it now\" takes you straight there."), 14.5f, Pal.sub).apply { setLineSpacing(0f, 1.2f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp) }
        col.addView(intro, lp(MATCH, WRAP).m(4.dp, 4.dp, 4.dp, 14.dp))
        var focusView: View? = null
        topics().forEachIndexed { i, t ->
            val card = card(t, t.id == focus)
            col.addView(card, lp(MATCH, WRAP).m(b = 10.dp))
            card.popIn(30L * minOf(i, 12), 16f)
            if (t.id == focus) focusView = card
        }
        focusView?.let { f -> sv.post { sv.smoothScrollTo(0, f.top - 8.dp) } }
    }

    private fun card(t: Topic, open: Boolean): View {
        val card = a.vbox().apply { background = round(Pal.card, 20f) }
        val head = a.hbox().apply { setPadding(14.dp, 14.dp, 14.dp, 14.dp); background = ripple(null, 20f) }
        val ic = FrameLayout(a).apply { background = round(t.color and 0x00FFFFFF or 0x24000000, 12f) }
        ic.addView(ImageView(a).apply { setImageDrawable(Ic(t.icon, t.color)) }, FrameLayout.LayoutParams(20.dp, 20.dp, Gravity.CENTER))
        head.addView(ic, lp(40.dp, 40.dp).m(r = 14.dp))
        head.addView(a.label(t.title, 15.5f, Pal.text, true), lp(0, WRAP, 1f))
        val chev = ImageView(a).apply { setImageDrawable(Ic("chev", Pal.sub)); rotation = if (open) 90f else 0f }
        head.addView(chev, lp(18.dp, 18.dp))
        card.addView(head, lp(MATCH, WRAP))

        val body = a.vbox().apply { setPadding(18.dp, 0, 18.dp, 18.dp); visibility = if (open) View.VISIBLE else View.GONE }
        val whatBox = a.vbox().apply { background = round(Pal.accentSoft, 14f); setPadding(14.dp, 12.dp, 14.dp, 12.dp) }
        whatBox.addView(a.label(L.t("¿Para qué sirve?", "What is it for?"), 13f, Pal.accent, true), lp(MATCH, WRAP))
        whatBox.addView(a.label(t.what, 14.5f, Pal.text).apply { setLineSpacing(0f, 1.2f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp) }, lp(MATCH, WRAP).m(t = 6.dp))
        body.addView(whatBox, lp(MATCH, WRAP))
        val demoBox = android.widget.FrameLayout(a).apply { background = round(Pal.bg, 16f) }
        val hasDemo = GuideDemo.forTopic(t.id) != null
        if (hasDemo) body.addView(demoBox, lp(MATCH, WRAP).m(t = 12.dp))
        fun attachDemo() { if (hasDemo && demoBox.childCount == 0) GuideDemo.forTopic(t.id)?.let { demoBox.addView(GuideDemo(a, it), android.widget.FrameLayout.LayoutParams(MATCH, WRAP)) } }
        fun detachDemo() { demoBox.removeAllViews() }
        if (open) attachDemo()
        body.addView(a.label(L.t("Cómo se usa", "How to use it"), 13f, Pal.sub, true), lp(MATCH, WRAP).m(t = 16.dp, b = 4.dp))
        t.steps.forEachIndexed { i, s ->
            val r = a.hbox().apply { gravity = Gravity.TOP }
            r.addView(a.label("${i + 1}", 13f, Color.WHITE, true).apply { gravity = Gravity.CENTER; background = round(t.color, 12f) }, lp(24.dp, 24.dp).m(r = 12.dp))
            r.addView(a.label(s, 14.5f, Pal.text).apply { setLineSpacing(0f, 1.2f); setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom + 4.dp) }, lp(0, WRAP, 1f))
            body.addView(r, lp(MATCH, WRAP).m(t = 10.dp))
        }
        t.tryIt?.let { go ->
            body.addView(a.label(L.t("Probar ahora", "Try it now"), 15f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; setPadding(16.dp, 13.dp, 16.dp, 13.dp)
                background = ripple(round(Pal.accent, 16f), 16f); setOnClickListener { go() }; press()
            }, lp(MATCH, WRAP).m(t = 18.dp))
        }
        card.addView(body, lp(MATCH, WRAP))

        head.setOnClickListener {
            val show = body.visibility != View.VISIBLE
            chev.animate().rotation(if (show) 90f else 0f).setDuration(220).start()
            if (show) {
                attachDemo()
                body.visibility = View.VISIBLE
                for (i in 0 until body.childCount) {
                    val c = body.getChildAt(i); c.alpha = 0f; c.translationY = 10f.dp
                    c.animate().alpha(1f).translationY(0f).setStartDelay(40L * i).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
                }
            } else { body.visibility = View.GONE; detachDemo() }
        }
        return card
    }
}

@Suppress("unused") private fun LinearLayout.n() {}
@Suppress("unused") private fun File.n() {}
