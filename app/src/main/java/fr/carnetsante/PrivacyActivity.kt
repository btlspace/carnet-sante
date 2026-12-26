package fr.carnetsante

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.carnetsante.ui.CarnetTheme

class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!LockSettings(this).allowScreenshots.value) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        // Read once: the theme cannot change while this page is open.
        val theme = ThemeSettings(this).mode.value
        setContent { CarnetTheme(theme) { Surface { Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("Vos données vous appartiennent", style = MaterialTheme.typography.headlineMedium)
            Text("Carnet Santé conserve les données et les PDF sur ce téléphone, dans un coffre chiffré. Aucun compte, serveur du développeur, traceur ou analyse d'usage n'est utilisé.")
            Text("Health Connect est facultatif. Vous choisissez un seul profil et les types à lire ou écrire. Les échanges ont lieu après déverrouillage. Seules les mesures saisies dans ce carnet peuvent être publiées ; les imports ne sont jamais republiés automatiquement.")
            Text("Les données publiées dans Health Connect sont accessibles selon les autorisations de Health Connect. Vous pouvez retirer ces permissions dans les réglages Android.")
            Text("Les rappels de médicaments sont facultatifs. Pour sonner coffre verrouillé, ils gardent hors du coffre, sur ce téléphone, l'identifiant du traitement, ses heures, ses dates de début et de fin, les réponses données depuis une notification jusqu'au prochain déverrouillage, l'heure prévue de chaque prise reportée avec « Plus tard » et l'heure où elle revient et, jusqu'à deux heures après l'heure prévue, les heures des prises déjà notées dans l'application, pour ne pas les rappeler, même pour un traitement sans rappel (avec son identifiant). Pour un traitement sans rappel, elles ne sont effacées qu'à la reprogrammation suivante des rappels : ouverture de l'appli, redémarrage du téléphone ou modification d'un rappel. Ils gardent aussi la dernière heure à laquelle les rappels ont été programmés. Le prénom, le médicament et la dose n'y sont conservés qu'avec « Rappel avec le nom du médicament ». Ils utilisent les notifications, les alarmes exactes si vous les autorisez et le redémarrage du téléphone pour se reprogrammer.")
            Text("La relance d'une prise sans réponse (une seule, une heure après le rappel) garde hors du coffre l'heure prévue de la prise et celle de la relance, jusqu'à la réponse ou la relance. Les rappels de rendez-vous gardent hors du coffre l'identifiant de chaque rendez-vous à venir dont le rappel est activé, sa date et son heure, le nombre de points à préparer et les rappels déjà affichés ; la spécialité, le soignant et le prénom n'y sont conservés qu'avec « Afficher le soignant et l'objet ». Sur l'écran verrouillé, la notification dit seulement « Rappel de rendez-vous ».")
            Text("Les widgets n'ouvrent jamais le coffre. « Prises du jour » affiche les heures des prises (le nom seulement avec « Rappel avec le nom du médicament ») et garde hors du coffre, pour la journée, l'identifiant et le statut des prises déjà notées. « Humeur » garde le niveau choisi et l'heure hors du coffre jusqu'au prochain déverrouillage, puis l'ajoute au journal ; il reste visible une heure sur l'écran d'accueil. « Carnet santé » (tout-en-un) réunit les trois avec les mêmes données. « Accès rapide », « Bébé » et les raccourcis n'affichent rien.")
            Text("Le chrono d'une tétée ou d'un biberon (suivi bébé) garde hors du coffre, sur ce téléphone, pendant qu'il tourne : l'heure de début, les minutes de chaque sein ou la durée du biberon, le sein en cours, s'il est en pause, l'heure de fin quand « Terminer » a été touché, pour un biberon son contenu (sans nom de lait) et les volumes tapés avant le chrono, l'identifiant du profil (sans nom) et s'il a été lancé dans la démo. Il est effacé dès que le repas est enregistré dans le coffre ou le chrono annulé (et, pour la démo, en la quittant). Sa notification « Tétée en cours » ou « Biberon en cours » montre le chrono et le sein ou l'heure de début, sans nom, y compris sur l'écran de verrouillage.")
            Text("Les réglages d'affichage (thème, unités de la glycémie et de la tension), l'identifiant du dernier profil affiché, sans nom, et la date et le nombre de points relevés de la dernière « Vérifier le coffre », sans nom de fichier, sont gardés hors du coffre, sur ce téléphone.")
            Text("Les cartes et papiers d'un profil (carte Vitale, mutuelle…) restent dans le coffre et la sauvegarde chiffrée. Photographiés dans l'application, ils ne passent pas par la galerie. « Envoyer » les transmet en PDF lisible à l'application que vous choisissez.")
            Text("Les exports PDF, JSON, CSV et ZIP sont lisibles par leurs destinataires. La sauvegarde .csbk est chiffrée par votre phrase secrète ; elle garde aussi les réglages de l'application, repris à sa restauration. Conservez cette phrase séparément : aucun service ne peut la récupérer.")
            Text("« Ajouter à l'agenda » ouvre l'agenda du téléphone avec le nom du soignant, la date et l'adresse ; le motif et la liste à préparer seulement si vous l'activez. L'application ne lit pas l'agenda.")
            Text("Vous pouvez supprimer un élément ou un profil depuis le carnet. La suppression dans Health Connect exige un choix explicite et ne concerne que les mesures créées par Carnet Santé.")
            Text("Le partage d'un profil est facultatif et désactivé par défaut. Une fois activé, l'application n'envoie que des fichiers chiffrés de bout en bout (AES-256-GCM), seulement à l'adresse que vous avez choisie, et seulement carnet déverrouillé. Trois stockages : Nextcloud clé en main (le QR code porte un lien protégé par mot de passe et la clé, jamais votre compte ; supprimer le lien dans Nextcloud coupe l'accès), WebDAV (le QR code ne porte que la clé) et dossier du téléphone (aucun réseau : une autre application de votre choix synchronise le dossier, et ne voit que des fichiers chiffrés). Quitter un partage garde le profil sur ce téléphone.")
            Text("La lecture avancée des ordonnances est facultative et désactivée par défaut. Son activation, après un écran d'accord, télécharge une fois un modèle d'IA (1,3 Go) depuis huggingface.co, qui voit alors l'adresse internet du téléphone et rien du carnet. Le modèle lit sur le téléphone : aucun document ni texte n'est envoyé. Il est rangé hors du coffre et des sauvegardes, et se supprime dans Réglages. La permission d'état du réseau sert seulement à attendre le Wi-Fi.")
            Text("Aucun serveur du développeur : le réseau ne sert qu'à joindre le stockage que vous choisissez, et, si vous activez la lecture avancée des ordonnances, à télécharger une fois son modèle depuis huggingface.co. La synchronisation est désactivée par défaut. Le développeur ne reçoit aucune donnée. Politique complète : github.com/btlspace/carnet-sante/blob/main/PRIVACY.md")
            Text("Carnet Santé ne pose pas de diagnostic et ne remplace pas l'avis d'un professionnel de santé.")
            Button(onClick = { finish() }) { Text("Fermer") }
        } } } }
    }
}
