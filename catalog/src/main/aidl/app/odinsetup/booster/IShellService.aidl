package app.odinsetup.booster;

import android.os.ParcelFileDescriptor;

interface IShellService {
    // Code de transaction réservé par Shizuku pour arrêter le service.
    void destroy() = 16777114;

    /** Exécute "sh -c command" ; [stdin] (peut être null) est copié sur l'entrée standard. Retourne "<code>\n<sortie>". */
    String run(String command, in ParcelFileDescriptor stdin) = 1;
}
