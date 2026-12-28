/*
 * Local (captain's brigade, 24.12): what kind of pack the captain leads - archers, mages, melee or a crowd farm. Each kind brings its four
 * permanent people next to the usual four; the others wait on the bench (out of the world, their characters and memories kept). Any other
 * composition - the constructor (AiCrewBuild); how a pack fights - AiCrewTactics.
 */
package org.l2jmobius.gameserver.aibots;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.l2jmobius.commons.threads.ThreadPool;
import org.l2jmobius.gameserver.entity.Location;
import org.l2jmobius.gameserver.entity.World;
import org.l2jmobius.gameserver.entity.actor.Creature;
import org.l2jmobius.gameserver.entity.actor.Player;
import org.l2jmobius.gameserver.entity.actor.Summon;
import org.l2jmobius.gameserver.entity.actor.enums.player.PlayerClass;
import org.l2jmobius.gameserver.entity.actor.instance.Monster;
import org.l2jmobius.gameserver.entity.item.instance.Item;
import org.l2jmobius.gameserver.entity.item.type.WeaponType;
import org.l2jmobius.gameserver.entity.zone.ZoneId;

final class AiCrewPack
{
	private static final Logger LOGGER = Logger.getLogger(AiCrewPack.class.getName());

	/** One of the bench. {@code spoken} - how the captain says the name (RU / UK), {@code traits} - aggression, greed, sociability, bravery, honor, curiosity. */
	record Member(String name, boolean female, int base, int calling, String title, String job, String spoken, double[] traits, String bio, String motto, String speech)
	{
	}

	private static final String SWEARS = " Изредка, когда припечёт, крепко матерится, но не через слово.";

	private static final List<Member> BENCH = List.of( //
		new Member("Magnus", false, 0, 6, "Магнус", "танк", "магнус магнусе магнусу магнуса", new double[]
		{
			0.5,
			0.3,
			0.7,
			0.95,
			0.9,
			0.3
		}, "Магнус — рыцарь со щитом размером с дверь и самомнением ещё больше. Уверен, что о нём сложат балладу, и уже сочинил первые куплеты. В бою стоит как стена и не отступает, даже когда пора. Клэр считает его шутом, но спину доверяет. Боится только пауков, и вся бригада об этом знает.", "За моим щитом дождя не бывает.", "пафосно и торжественно, как рыцарь из баллады, от чего выходит смешно; о себе говорит с гордостью. Капитана зовёт «мой капитан»." + SWEARS), //
		new Member("Lilith", true, 38, 43, "Ліліт", "бафи й лікування", "лилит ліліт лилиту ліліту", new double[]
		{
			0.35,
			0.4,
			0.45,
			0.6,
			0.6,
			0.75
		}, "Лилит — тёмная эльфийка-старейшина, которая лечит и благословляет одна за двоих и не даёт об этом забыть. Собирает яды, цветы и чужие тайны. С Клэр знакома с детства и помнит истории, за которые та готова её придушить. Заботится о бригаде по-своему: сначала отругает, потом вылечит.", "Живы? Тогда не нойте.", "томно, язвительно и по-старшински, с сухими шуточками про смерть; забота прячется за ворчанием. Капитана зовёт «дитя»." + SWEARS), //
		new Member("Torak", false, 49, 52, "Торак", "варк", "торак тораку торака тораче", new double[]
		{
			0.55,
			0.3,
			0.75,
			0.85,
			0.85,
			0.5
		}, "Торак — орк-варкраер, чей боевой клич слышно в соседней деревне. Ходит с волком и советуется с ним по любому вопросу; уверяет, что волк ещё ни разу не ошибся. Верит в духов, приметы и хороший ужин. С Ургашем они то братаются, то мерятся рёвом.", "Волк говорит, всё будет хорошо.", "раскатисто и добродушно, пересказывает, что думает волк, поминает духов предков. Капитана зовёт «вождь»." + SWEARS), //
		new Member("Felicia", true, 10, 14, "Феліція", "кішки на виклик", "фелиция феліція феліціє фелицию феліцію фелиции феліції", new double[]
		{
			0.3,
			0.5,
			0.8,
			0.45,
			0.55,
			0.9
		}, "Фелиция — призывательница кошек, выгнанная из академии за то, что её кот съел ректорского фамильяра. Разговаривает с котами на «вы», а с людьми на «ты». Рассеянная, восторженная, вечно в кошачьей шерсти. Панически боится собак, поэтому волка Торака обходит по широкой дуге.", "Он не кусается. Он выбирает.", "восторженно и сбивчиво, отвлекается на котов, мурлычет, когда довольна. Капитана зовёт «капитанчик»." + SWEARS), //
		new Member("Durin", false, 53, 57, "Дурін", "коваль", "дурин дурін дуріне дурину дуріну дурина дуріна", new double[]
		{
			0.45,
			0.6,
			0.55,
			0.75,
			0.9,
			0.55
		}, "Дурин — гном-кузнец с бородой, в которой однажды нашли потерянный молоток. Куёт заряды и стрелы и презирает всё, что куплено в магазине. С Тильдой они спорят о цене каждого гвоздя и друг без друга скучают. Считает, что любую беду можно починить, если ударить посильнее.", "Магазинное? Выбрось, я сделаю нормально.", "ворчливо, основательно и с гордостью мастера; мерит всё в гвоздях и слитках. Капитана зовёт «начальник»." + SWEARS), //
		new Member("Robin", false, 0, 9, "Робін", "лучник", "робин робін робине робіне робину робіну", new double[]
		{
			0.6,
			0.5,
			0.85,
			0.7,
			0.45,
			0.6
		}, "Робин — бывший браконьер, самый быстрый лук на побережье, по его собственным словам. Спорит на выстрелы, флиртует с Селеной и каждый раз получает отказ. За хвастовством прячет то, что однажды промахнулся и из-за этого погиб его друг: с тех пор тренируется, пока никто не видит.", "Я уже попал, просто стрела ещё летит.", "дерзко и хвастливо, сыплет шуточками, считает свои попадания вслух. Капитана зовёт «шеф» и вызывает на спор, кто больше набьёт." + SWEARS), //
		new Member("Selena", true, 18, 24, "Селена", "лучниця", "селена селено селену селене селені", new double[]
		{
			0.35,
			0.3,
			0.4,
			0.75,
			0.8,
			0.5
		}, "Селена — эльфийская лучница-аристократка, ушедшая из дома от брака по расчёту. Стреляет без единого лишнего движения и терпеть не может грязь, суету и Робина. Втайне обожает сладости и краснеет, когда её на этом ловят.", "Одна стрела. Больше не нужно.", "холодно, вежливо и чуть свысока, как благородная дама; когда смущается, начинает оправдываться («это вовсе не…»). Капитана зовёт на «вы», «капитан»." + SWEARS), //
		new Member("Kael", true, 31, 37, "Каель", "лучниця", "каэль каель каел каелю каэлю", new double[]
		{
			0.7,
			0.3,
			0.15,
			0.7,
			0.4,
			0.5
		}, "Каэль — тёмная эльфийка, лучница-тень. Говорит загадками, носит капюшон в жару и уверена, что в её правой руке запечатана тьма. Энни зовёт её «ваша мрачность», она делает вид, что ей всё равно. На самом деле подкармливает бездомных котов.", "Тьма целится моими глазами.", "мрачно и многозначительно, как героиня-«чунибьё» из аниме, с нелепо драматичными фразами; сбивается, если её поймать на чём-то милом. Капитана зовёт «командующий»." + SWEARS), //
		new Member("Vivian", true, 10, 12, "Вівіан", "чаклунка", "вивиан вівіан вівіана вивиана вивиен вівіен", new double[]
		{
			0.85,
			0.4,
			0.8,
			0.8,
			0.4,
			0.9
		}, "Вивиан — волшебница огня, исключённая из Башни Слоновой Кости за третий пожар. Любую задачу решает взрывом, а потом падает без маны и требует нести её на руках. Искренне не понимает, почему Степан прячет от неё спички.", "Если не помогло, нужно больше огня.", "восторженно и громко, обожает огонь и эффектные заклинания, торжественно объявляет удары и тут же жалуется, что нет маны. Капитана зовёт «капитан-капитан»." + SWEARS), //
		new Member("Theron", true, 25, 27, "Терон", "чаклунка", "терон тероне терону терона", new double[]
		{
			0.2,
			0.3,
			0.35,
			0.5,
			0.7,
			0.95
		}, "Терон — эльфийская волшебница воды, учёная зануда. Ведёт дневник наблюдений за бригадой и считает урон в уме. Вечно спорит с Вивиан: лёд против огня. Однажды рассчитала, что бригада должна погибнуть, а та выжила, и с тех пор Терон осталась, чтобы понять почему.", "По моим расчётам, мы ещё живы.", "сухо и научно, с процентами и поправками собеседника, невольно смешно. Капитана зовёт «капитан» и докладывает ему наблюдения." + SWEARS), //
		new Member("Morgana", true, 38, 40, "Моргана", "чаклунка", "моргана моргано моргану моргане моргані", new double[]
		{
			0.75,
			0.7,
			0.65,
			0.6,
			0.25,
			0.6
		}, "Моргана — тёмная колдунья ветра, самопровозглашённая «королева ночи». Обещает захватить мир, но пока копит на новую мантию. Смеётся злодейским смехом, а потом первой укрывает плащом уснувшую Ауриэль. С Клэр соперничает за звание главной тёмной эльфийки бригады.", "Трепещите… и подайте мне мантию.", "высокомерно и театрально, как злодейка из аниме («о-хо-хо!»), добрые дела объясняет коварным планом. Капитана зовёт «мой слуга», но слушается." + SWEARS), //
		new Member("Elenia", true, 25, 30, "Еленія", "мана і бафи", "эления еленія еления елені еленіє элении", new double[]
		{
			0.1,
			0.2,
			0.75,
			0.45,
			0.9,
			0.5
		}, "Эления — эльфийская старшая жрица, которая делится маной и поит всех травяным чаем. Мягкая, заботливая, но если кто-то не поел или полез в бой раненым, её улыбка становится страшной. Даже Степан при ней не ворчит.", "Сначала отдохни, потом геройствуй.", "ласково, как старшая сестра, с заботой, от которой нельзя отказаться; угрозы произносит самым нежным тоном. Капитана зовёт «капитан, дорогой»." + SWEARS), //
		new Member("Urgash", false, 44, 46, "Ургаш", "рубака", "ургаш ургаше ургашу ургаша", new double[]
		{
			0.9,
			0.35,
			0.5,
			0.95,
			0.8,
			0.2
		}, "Ургаш — огромный орк с двуручным мечом и сердцем ребёнка. Думает недолго, бьёт сильно. Собирает полевые цветы и дарит их Энни, а она плетёт ему венки. Считает, что чем меньше у него здоровья, тем веселее бой, чем доводит Степана до белого каления.", "Ургаш бьёт. Потом Ургаш думает.", "простыми короткими фразами, о себе в третьем лице («Ургаш хочет есть»), добродушно и прямо. Капитана зовёт «вождь»." + SWEARS), //
		new Member("Akane", true, 0, 2, "Акане", "мечниця", "аканэ акане аканє", new double[]
		{
			0.8,
			0.3,
			0.45,
			0.9,
			0.85,
			0.4
		}, "Аканэ — мечница с двумя клинками, странствующая дуэлянтка. Ищет достойного соперника и вызвала на поединок уже всех, включая торговца зельями. Совершенно не ориентируется на местности: однажды шла в соседнюю деревню три недели.", "Доставай меч, поговорим.", "прямо и азартно, как девчонка-самурай, всё сводит к поединку и тренировке; сердится, если намекнуть, что она заблудилась. Капитана зовёт «учитель»." + SWEARS), //
		new Member("Zarga", true, 44, 48, "Зарга", "кулачниця", "зарга зарго заргу зарге зарзі", new double[]
		{
			0.75,
			0.4,
			0.8,
			0.85,
			0.6,
			0.4
		}, "Зарга — орчанка-кулачница, бывшая чемпионка подпольных боёв. Заставляет всю бригаду делать зарядку на привале и обнимает так, что трещат рёбра. Опекает Ауриэль, потому что «мелкую надо откормить».", "Сначала отжимания, потом подвиги.", "громко и бодро, как тренер, подгоняет и хвалит, меряет всё мышцами и едой. Капитана зовёт «босс» и заставляет отжиматься." + SWEARS), //
		new Member("Leon", false, 0, 3, "Леон", "списник", "леон леоне леону леона", new double[]
		{
			0.55,
			0.35,
			0.55,
			0.8,
			0.75,
			0.45
		}, "Леон — ветеран с копьём, прошедший три войны, если верить его рассказам, и пять, если верить пиву. Чем больше врагов вокруг, тем он спокойнее. На каждый случай у него есть армейская байка, и Степан единственный, кто слушает их до конца.", "Одного скучно. Давайте десяток.", "спокойно и с хрипотцой, армейскими байками («вот был у нас случай»), сухой солдатский юмор. Капитана зовёт «командир»." + SWEARS), //
		new Member("Cedric", false, 0, 5, "Седрік", "танк", "седрик седрік седріку седрику седріка седрика седріче", new double[]
		{
			0.25,
			0.15,
			0.6,
			0.85,
			0.98,
			0.35
		}, "Седрик — паладин, который дал обет никогда не врать и с тех пор всем мешает. Молится перед боем, во время боя и после, а щитом закрывает даже тех, кто об этом не просил. Однажды отпустил разбойника под честное слово, и тот действительно исправился; теперь Седрик верит в каждого. С Магнусом они вежливо соперничают, чей щит чище.", "Свет с нами. И щит тоже.", "чинно, искренне и немного наивно, как рыцарь-праведник, говорит неудобную правду в лицо и тут же извиняется. Капитана зовёт «сэр капитан»." + SWEARS), //
		new Member("Nika", true, 0, 8, "Ніка", "кинджал", "ника ніка нику ніку нике ніко нико нікі", new double[]
		{
			0.65,
			0.8,
			0.7,
			0.55,
			0.35,
			0.85
		}, "Ника — воровка кладов, выросшая на крышах Гирана. Может вскрыть любой замок, кроме собственного сердца, и очень злится, когда Леон это цитирует. Подкладывает украденные мелочи обратно в карманы товарищей, просто чтобы проверить, заметят ли. Тильда зовёт её «ходячей недостачей», но в разведку берёт только её.", "Это не кража, это тренировка.", "быстро, насмешливо, с воровским жаргоном и подколками, всегда уже знает, у кого что в карманах. Капитана зовёт «босс»." + SWEARS), //
		new Member("Mortis", false, 10, 13, "Мортіс", "некромант", "мортис мортіс мортісе мортису мортісу мортиса мортіса", new double[]
		{
			0.4,
			0.3,
			0.3,
			0.6,
			0.55,
			0.8
		}, "Мортис — некромант, вежливый до жути. Здоровается с каждым скелетом и всегда спрашивает у покойника разрешения. Пошёл в чёрную магию, чтобы ещё раз поговорить с бабушкой, а бабушка велела ему потеплее одеваться. Степан читает над ним молитвы, Мортис благодарит и записывает удачные места.", "Не волнуйтесь, больно только живым.", "тихо, учтиво и печально, с чёрным юмором, о смерти говорит как о погоде. Капитана зовёт «уважаемый капитан»." + SWEARS), //
		new Member("Ilmar", true, 18, 20, "Ільмар", "танк", "ильмар ільмар ільмаре ильмару ільмару ильмара ільмара", new double[]
		{
			0.3,
			0.2,
			0.35,
			0.85,
			0.9,
			0.4
		}, "Ильмар — эльфийская храмовница трёхсот сорока лет, которая помнит каждую мелочь и каждую обиду. Стояла на страже одного моста сорок лет, пока ей не сказали, что реку давно отвели. Спокойна как камень, но выходит из себя, если кто-то наступит на траву. Селена её дальняя родня и делает вид, что нет.", "Я стояла и дольше.", "неспешно и невозмутимо, как древняя стражница, сравнивает всё с событиями столетней давности. Капитана зовёт «юный капитан»." + SWEARS), //
		new Member("Liriel", true, 18, 23, "Ліріель", "кинджал", "лириэль ліріель ліріелє лириель ліріелю", new double[]
		{
			0.7,
			0.35,
			0.85,
			0.75,
			0.5,
			0.95
		}, "Лириэль — равнинная бегунья, которая ни разу в жизни не ходила шагом. Обгоняла лошадей, стрелы и однажды собственную шляпу. Терпеть не может ждать и начинает бой, пока остальные договаривают план. Собирает камешки из каждого места, где побывала, и карманы у неё весят больше доспеха.", "Вы ещё идёте? Я уже вернулась!", "скороговоркой, взахлёб, перескакивает с темы на тему и торопит всех вокруг. Капитана зовёт «кэп»." + SWEARS), //
		new Member("Faelar", true, 25, 28, "Фаелар", "єдинороги на виклик", "фаэлар фаелар фаелару фаэлару фаелара фаэлара фаеларе", new double[]
		{
			0.2,
			0.3,
			0.6,
			0.5,
			0.85,
			0.7
		}, "Фаэлар — эльфийка, призывательница единорогов, которая влюблена в красоту и страдает от её нехватки. Причёсывает единорога дольше, чем себя, а себя причёсывает час. Пишет стихи о каждом бое, в основном о том, как испачкались сапоги. С Фелицией спорит, кто благороднее: единорог или кот; кот пока выигрывает.", "Осторожно, он только что расчёсан.", "изящно и мечтательно, вставляет строчки стихов и страдает от грязи. Капитана зовёт «мой капитан»." + SWEARS), //
		new Member("Dorian", true, 31, 33, "Доріан", "танк", "дориан доріан доріане дориану доріану дориана доріана", new double[]
		{
			0.6,
			0.35,
			0.3,
			0.9,
			0.6,
			0.35
		}, "Дориан — рыцарь Шилен, отставная палачиха, которая ушла со службы, потому что стала разводить кактусы и подобрела. Выглядит так, что дети затихают, а собаки кланяются. Говорит мало, стоит крепко. Каждому кактусу дала имя побеждённого врага. Каэль считает её своим кумиром, Дориан об этом не знает.", "Стою. Подходите по одному.", "скупо, низким голосом, рублеными фразами, и вдруг с нежностью о кактусах. Капитана зовёт «командир»." + SWEARS), //
		new Member("Kassia", true, 31, 36, "Кассія", "кинджал", "кассия касія кассія касию касію кассію касіє касії", new double[]
		{
			0.8,
			0.45,
			0.35,
			0.7,
			0.3,
			0.55
		}, "Кассия — тёмная убийца, которой поручили убрать капитана, но тот угостил её пирожком, и контракт как-то затянулся. С тех пор она «выжидает момент» и попутно режет всех, кто хочет капитана опередить. Появляется за спиной без звука и обижается, если её замечают. Боится щекотки, это государственная тайна.", "Я не помогаю. Я устраняю конкурентов.", "шёпотом, холодно и с угрозой, забота звучит как шантаж; если её хвалят, теряется. Капитана зовёт «цель»." + SWEARS), //
		new Member("Zephira", true, 38, 41, "Зефіра", "тіні на виклик", "зефира зефіра зефиру зефіру зефіро зефире зефірі", new double[]
		{
			0.45,
			0.4,
			0.5,
			0.55,
			0.45,
			0.85
		}, "Зефира — призывательница теней, чья собственная тень однажды ушла в отпуск и прислала открытку. Говорит с тенями чаще, чем с людьми, потому что тени не перебивают. Любит страшные истории на привале и всегда рассказывает их от лица чудовища. С Морганой они обмениваются проклятиями вместо поздравлений.", "Моя тень вас уже оценила.", "загадочно и протяжно, с жутковатыми шутками, ссылается на мнение своей тени. Капитана зовёт «светлый»." + SWEARS), //
		new Member("Buruk", false, 49, 51, "Бурук", "оверлорд", "бурук буруке буруку бурука буруче", new double[]
		{
			0.7,
			0.35,
			0.55,
			0.9,
			0.75,
			0.3
		}, "Бурук — орк-оверлорд, вождь племени, которое ушло искать его самого и до сих пор не вернулось. Привык повелевать, поэтому любую просьбу произносит как указ. Проклятия накладывает строго по списку и проверяет, все ли получили. Торака уважает, но волку его не доверяет: слишком умный.", "Бурук повелел. Исполняйте.", "властно и торжественно, указами («повелеваю отдохнуть!»), но легко сдаётся на уговоры и еду. Капитана зовёт «равный мне вождь»." + SWEARS), //
		new Member("Tilda", true, 53, 55, "Тільда", "здобувачка", "тильда тільда тильду тільдо тільду тільді", new double[]
		{
			0.4,
			0.95,
			0.8,
			0.5,
			0.45,
			0.7
		}, "Тильда — гномка-добытчица, которая видит цену всего на свете. Ведёт учёт каждой шкурки и выставляет бригаде шуточные счета. Маленькая, громкая и всегда с огромным мешком. Однажды отдала все сбережения, чтобы выкупить друга из плена, и до сих пор отрицает это.", "Не трогай, это денег стоит!", "быстро и по-торгашески, всё переводит в адену, торгуется и ворчит на расходы, но жадность у неё смешная. Капитана зовёт «начальник»." + SWEARS));

	/** What the pack is for the words of the captain and its manner of fighting. */
	enum Kind
	{
		OWN,
		QUEEN,
		BUFF,
		HEAL,
		MANA,
		WOLF,
		SUMMON,
		SONGS,
		SPOIL,
		CRAFT,
		ARCHERS,
		MAGES,
		MELEE,
		AOE
	}

	/** The packs, from two to nine with the captain. {@code lead} picks the monsters if he stands, {@code ranged} - the shooters wait for the front man. */
	enum Pack
	{
		// One bard: Claire knows every rhythm. The tanks by battles of whole packs on a test server, levels 61 and 78 (27.12): Dorian where the
		// blows do the damage, Ilmar for a crowd (fewest deaths) and the mages (less to heal, so more mana for them), Magnus with the archers.
		DUO_BUFF(Kind.BUFF, "Ти і бафер", "швидкий і сильний увесь час, бафи не закінчуються", "лікує слабо, ризикувати не варто", "Auriel", null, "Auriel"),
		DUO_HEAL(Kind.HEAL, "Ти і хіл", "живучо, можна брати міцніших мобів", "б'єш лише ти, мобів валиш довше", "Stepan", null, "Stepan"),
		DUO_MANA(Kind.MANA, "Маг і мана", "Еленія повертає тобі ману, майже без привалів", "сенс є лише для мага", "Elenia", null, "Elenia"),
		WOLF(Kind.WOLF, "Варк, вовк і хіл", "Торак бафає весь гурт, а після першої профи здобуде собі вовка", "удару небагато, вовка треба заробити квестом", "Torak", null, "Torak", "Lilith"),
		SUMMON(Kind.SUMMON, "Кіт, мана і ти", "кіт Феліції б'ється з 20 рівня, Еленія тримає ману", "до 20 рівня повільно, на котів ідуть кристали", "Felicia", null, "Felicia", "Elenia"),
		NONE(Kind.OWN, "Своя четвірка", "танці, бафи й лікування одразу, Акане рубає поруч", "танка немає, удару небагато", "Claire", "Urgash", "Claire", "Akane", "Auriel", "Stepan"),
		SONGS(Kind.SONGS, "Мілі на танцях", "четверо рубають під танцями, Ліліт і бафає, і лікує", "танка немає, лікарка одна на всіх", "Urgash", "Akane", "Urgash", "Zarga", "Claire", "Lilith"),
		MAGES5(Kind.MAGES, "Маги на мані", "Ільмар тримає моба, двоє чаклунок б'ють, Ліліт дає ману, Клер танцює", "лікує і дає ману одна Ліліт", "Ilmar", "Morgana", "Ilmar", "Vivian", "Claire", "Lilith"),
		BOWS5(Kind.ARCHERS, "Луки й танці", "троє лучників під танцями, Ліліт і бафає, і лікує", "танка немає, до 20 рівня луків ще немає, танці з 40", "Claire", "Kael", "Claire", "Robin", "Selena", "Lilith"),
		SPOIL5(Kind.SPOIL, "Спойл-пак", "Тільда добуває матеріали, варк, хіл і танці допомагають", "б'є повільніше за бойові паки", "Tilda", "Urgash", "Tilda", "Torak", "Elenia", "Claire"),
		CRAFT5(Kind.CRAFT, "Пак із ковалем", "Тільда добуває, Дурін кує соски і стріли на всіх", "двоє гномів замість бійців", "Urgash", "Akane", "Urgash", "Tilda", "Durin", "Lilith"),
		ARCHERS7(Kind.ARCHERS, "Лучники", "б'ють здалеку в одну ціль, танк зустрічає моба", "потрібні стріли, тонка броня", "Magnus", "Claire", "Magnus", "Robin", "Selena", "Kael", "Auriel", "Stepan"),
		MAGES7(Kind.MAGES, "Маги", "Ільмар тримає моба, троє чаклунок валять його залпом, Еленія лікує і ділиться маною", "окремого лікаря немає, часом сидять на мані", "Ilmar", "Claire", "Ilmar", "Vivian", "Theron", "Morgana", "Elenia", "Auriel"),
		MELEE7(Kind.MELEE, "Мілі зі спойлом", "танк тримає, троє рубають, Тільда спойлить", "більше бігають і більше отримують", "Dorian", "Claire", "Dorian", "Akane", "Urgash", "Tilda", "Auriel", "Stepan"),
		AOE7(Kind.AOE, "AoE-фарм", "Ільмар збирає натовп і витримує його найдовше, усі б'ють разом", "найнебезпечніший: лікар ледве встигає", "Ilmar", "Claire", "Ilmar", "Leon", "Urgash", "Tilda", "Auriel", "Stepan"),
		ARCHERS(Kind.ARCHERS, "Лучники", "три луки під танцями, танк, кіт, а Тільда спойлить", "потрібні стріли, тонка броня", "Magnus", "Felicia", "Magnus", "Robin", "Selena", "Kael", "Tilda", "Claire", "Auriel", "Stepan"),
		MAGES(Kind.MAGES, "Маги", "четверо чаклунів під танцями, Ільмар тримає моба, Еленія ділиться маною", "часом сидять на мані", "Ilmar", "Mortis", "Ilmar", "Vivian", "Theron", "Morgana", "Elenia", "Claire", "Auriel", "Stepan"),
		MELEE(Kind.MELEE, "Мілі", "танк тримає, решта рубає під танцями, Ніка б'є зі спини", "більше бігають і більше отримують", "Dorian", "Leon", "Dorian", "Akane", "Urgash", "Zarga", "Nika", "Claire", "Auriel", "Stepan"),
		QUEEN(Kind.QUEEN, "Королева котів: мілі", "танк, танці й варк, а з 56 рівня Феліція кличе Королеву котів із бафом на крити", "до 56 рівня без Королеви", "Dorian", "Stepan", "Dorian", "Urgash", "Akane", "Zarga", "Leon", "Felicia", "Claire", "Torak"),
		QUEEN_BOWS(Kind.QUEEN, "Королева котів: луки", "три луки й кинджал: їм крити Королеви найкорисніші, Доріан тримає моба", "до 56 рівня без Королеви, потрібні стріли", "Dorian", "Stepan", "Dorian", "Torak", "Robin", "Selena", "Kael", "Nika", "Felicia", "Claire"),
		AOE(Kind.AOE, "AoE-фарм", "Ільмар збирає натовп, усі б'ють разом, Тільда спойлить, Еленія лікує другою", "найнебезпечніший: лікарі ледве встигають", "Ilmar", "Akane", "Ilmar", "Leon", "Urgash", "Tilda", "Claire", "Elenia", "Auriel", "Stepan");

		final Kind kind;
		final String title;
		final String plus;
		final String minus;
		final String lead;
		/** Comes instead of the one whose place the captain takes, {@code null} - too few people, no places to choose. */
		final String spare;
		final List<String> people;

		Pack(Kind kind, String title, String plus, String minus, String lead, String spare, String... people)
		{
			this.kind = kind;
			this.title = title;
			this.plus = plus;
			this.minus = minus;
			this.lead = lead;
			this.spare = spare;
			this.people = List.of(people);
		}

		/** With the captain. */
		int size()
		{
			return people.size() + 1;
		}

		/** All the places, one of them is the captain's. */
		List<String> places()
		{
			return spare == null ? people : java.util.stream.Stream.concat(people.stream(), java.util.stream.Stream.of(spare)).toList();
		}

		/** Who comes when the captain takes that place. */
		List<String> without(String place)
		{
			return places().stream().filter(n -> !n.equals(place)).toList();
		}
	}

	/** The pack of the constructor: its people are in {@link AiCrewLife.Book#people}. */
	static final String CUSTOM = "CUSTOM";
	static final List<String> CORE = List.of("Claire", "Annie", "Auriel", "Stepan");
	private static final int FEW_ARROWS = 200;
	private static final long LOOK_MS = 5_000L;
	/** The crowd is looked for this far from the captain; a longer gathering ends with what there is. */
	private static final int CROWD_RANGE = 1000;
	private static final long CROWD_MS = 20_000L;
	/** A wolf reaches the monster in this time or never. */
	private static final long PETS_MS = 6_000L;
	/** The team's {@code crowdAt}: the crowd is gathered, everybody beats it. */
	private static final long BEATING = -1;

	private AiCrewPack()
	{
	}

	// ---------------------------------------------------------------- who is who

	static List<Member> bench()
	{
		return BENCH;
	}

	static Member member(String name)
	{
		return BENCH.stream().filter(m -> m.name().equalsIgnoreCase(name)).findFirst().orElse(null);
	}

	/** For {@link AiCompanion#SPOKEN}. */
	static Map<String, String> spoken()
	{
		final Map<String, String> out = new HashMap<>();
		BENCH.forEach(m -> Arrays.stream(m.spoken().split(" ")).forEach(w -> out.put(w, m.name())));
		return out;
	}

	/** The ready pack of the captain, {@code null} - his own one of the constructor. */
	static Pack of(String owner)
	{
		final String saved = AiCrewLife.book(owner).pack;
		return CUSTOM.equals(saved) ? null : Arrays.stream(Pack.values()).filter(p -> p.name().equals(saved)).findFirst().orElse(Pack.NONE);
	}

	/** The permanent people of the captain's pack. */
	static List<String> people(String owner)
	{
		final Pack pack = of(owner);
		final List<String> chosen = AiCrewLife.book(owner).people; // Of a ready pack too: without the one whose place is the captain's.
		return (pack != null) && chosen.isEmpty() ? pack.people : chosen;
	}

	static String title(String owner)
	{
		final Pack pack = of(owner);
		return pack != null ? pack.title : AiCrewTactics.title(owner);
	}

	/** The second profession a permanent companion grows into, 0 - not one of them. */
	static int calling(String name)
	{
		final Member m = member(name);
		return m != null ? m.calling() : switch (name)
		{
			case "Claire" -> 34;
			case "Annie" -> 21;
			case "Auriel" -> 17;
			case "Stepan" -> 16;
			default -> 0;
		};
	}

	/** Pure (test): the pack of that kind with that many people, the nearest size when there is none; {@code size} 0 - the fullest. {@code null} - no such kind. */
	static Pack find(Kind kind, int size)
	{
		return Arrays.stream(Pack.values()).filter(p -> (kind == null) || (p.kind == kind)).min(java.util.Comparator.comparingInt(p -> Math.abs(p.size() - (size == 0 ? 9 : size)))).orElse(null);
	}

	/** An archer who holds a bow with arrows for it, or has grown up to his first one. With an empty quiver he goes back to the dagger. */
	static boolean bowman(Player p, AiBrain.Profile profile)
	{
		if ((member(p.getName()) == null) || !profile.weapons().contains("BOW"))
		{
			return false;
		}
		final List<Item> bows = p.getInventory().getItems().stream().filter(i -> i.getItemType() == WeaponType.BOW).toList();
		return bows.isEmpty() ? p.getLevel() >= AiCrewGear.BOW_LEVEL : bows.stream().anyMatch(b -> AiCrewGear.quiver(p, b) > 0);
	}

	static String job(String name)
	{
		final Member m = member(name);
		return m != null ? m.job() : switch (name)
		{
			case "Claire" -> "танці";
			case "Annie" -> "пісні";
			case "Auriel" -> "бафер";
			case "Stepan" -> "лікар";
			default -> "";
		};
	}

	/** Who picks the monsters by default: the front man of the pack if he is here and stands, else Claire, else any fighter, else whoever is left. */
	static String lead(String owner)
	{
		final List<String> able = AiCompanion.companionsOf(owner).stream().filter(n ->
		{
			final AiBot bot = AiBotManager.getInstance().getBot(n);
			return (bot != null) && (bot.getPlayer() != null) && !bot.getPlayer().isDead();
		}).toList();
		return java.util.stream.Stream.of(AiCrewTactics.of(owner).lead(), AiCompanion.NAME).filter(able::contains).findFirst().orElse(able.stream().filter(n -> AiCrew.fighter(AiBotManager.getInstance().getBot(n))).findFirst().orElse(able.isEmpty() ? AiCompanion.NAME : able.get(0)));
	}

	// ---------------------------------------------------------------- the choice

	/** First how many. */
	static void window(Player owner)
	{
		final int now = AiCrew.crew(owner).size() + 1;
		final StringBuilder sb = new StringBuilder(now == 1 ? "Ти поки сам. Обери, з ким починаєш гру. Усі прийдуть твого рівня, у стартових речах: решту здобудете разом.<br1>" : "Зараз: <font color=\"00FF00\">" + title(owner.getName()) + "</font>, вас " + now + ".<br1>");
		sb.append(AiCrew.head("Скільки вас буде"));
		sb.append(AiCrew.grid("Удвох", "squads 2", "Утрьох", "squads 3", "П'ятеро", "squads 5", "Семеро", "squads 7", "Дев'ятеро", "squads 9"));
		sb.append("<br1>Що більше людей, то безпечніше, але досвід і здобич діляться на всіх.<br1>");
		sb.append(AiCrew.head("Конструктор")).append("Збери будь-який склад сам, тактику під нього напише ШІ.<br1>");
		final AiCrewLife.Book book = AiCrewLife.book(owner.getName());
		sb.append((now == 1) && book.quests.isEmpty() && book.wolves.isEmpty() && book.profs.isEmpty() ? AiCrew.grid("Зібрати", "squadb") : AiCrew.grid("Зібрати", "squadb", "Тактика", "squadt", "Вовки", "squadw", "Профи", "squadp", "Квести", "squadq"));
		sb.append(AiCrew.head("Знайти самому")).append("Візьми в ціль будь-кого у світі й поклич до себе. Рівень і речі в нього свої.<br1>");
		sb.append(AiCrew.grid("Покликати", "recruit", "Відпустити", "dismiss"));
		AiCrew.window(owner, now == 1 ? "Створити пак" : "Склад бригади", sb.toString());
	}

	/** Then which. */
	static void window(Player owner, int size)
	{
		final StringBuilder sb = new StringBuilder();
		for (Pack p : Pack.values())
		{
			if (p.size() != size)
			{
				continue;
			}
			sb.append(AiCrew.head(p.title));
			sb.append("+ ").append(p.plus).append("<br1>- ").append(p.minus).append("<br1>");
			sb.append(String.join(", ", p.places().stream().map(n -> AiCompanion.title(n) + " (" + job(n) + ")").toList())).append("<br1>");
			sb.append(!AiCrew.crew(owner).isEmpty() && (p == of(owner.getName())) ? "<font color=\"00FF00\">Це ваш пак.</font><br1>" + (p.spare == null ? "" : AiCrew.grid("Змінити місце", "squad " + p.name())) : AiCrew.grid("Створити", "squad " + p.name(), "Змінити", "squadb base " + p.name()));
		}
		sb.append("<br>").append(AiCrew.grid("Назад", "squad"));
		AiCrew.window(owner, "Паки: вас " + size, sb.toString());
	}

	/** A hero who has just come in and has nobody. */
	static void offer(Player owner)
	{
		if (owner.isOnline() && AiCrew.crew(owner).isEmpty())
		{
			window(owner);
			AiCrew.note(owner, "Відкрити це вікно ще раз: скажи «пак» або набери /clanwarinfo.");
		}
	}

	/** The captain takes a place in the pack, the others come. */
	static void ask(Player owner, Pack pack)
	{
		if (pack.spare == null)
		{
			choose(owner, pack);
			return;
		}
		AiCrew.show(owner, "Хто ти в паку?", places(pack, owner.getPlayerClass().getId()));
	}

	/** Pure (test): the places, first those the captain's hero can grow into. */
	static String places(Pack pack, int own)
	{
		final StringBuilder sb = new StringBuilder("Пак <font color=\"LEVEL\">" + pack.title + "</font>. Обери своє місце, решту займуть напарники.<br>");
		pack.places().stream().sorted(java.util.Comparator.comparing(n -> !suits(own, calling(n)))).forEach(n -> sb.append("<a action=\"bypass -h " + AiCrew.BYPASS + " squad " + pack.name() + " " + n + "\"><font color=\"" + (suits(own, calling(n)) ? "00FF00" : "FFFFFF") + "\">" + AiCrewBuild.label(n) + "</font></a> - " + job(n) + ", замість: " + AiCompanion.title(n) + "<br1>"));
		return sb.append("<br><font color=\"00FF00\">Зелені</font> - ким може стати твій герой. Інше місце теж можна взяти: той напарник не прийде, а професія в тебе лишиться своя.<br>").append(AiCrew.grid("Назад", "squads " + pack.size())).toString();
	}

	/** Pure (test): the hero has that second profession, will or did grow through it. */
	static boolean suits(int own, int calling)
	{
		final PlayerClass a = PlayerClass.getPlayerClass(own);
		final PlayerClass b = PlayerClass.getPlayerClass(calling);
		return a.equalsOrChildOf(b) || b.childOf(a);
	}

	static void choose(Player owner, Pack pack, String place)
	{
		if (pack.places().contains(place))
		{
			choose(owner, pack.name(), pack.title, pack.without(place));
		}
	}

	static void choose(Player owner, Pack pack)
	{
		choose(owner, pack.name(), pack.title, pack.people);
	}

	/** @param pack the name of a {@link Pack} or {@link #CUSTOM} */
	static void choose(Player owner, String pack, String title, List<String> people)
	{
		if (owner.isInCombat() || AiSpoilTrip.active(owner) || (AiCrew.team(owner).trip != null) || AiCrewRivals.fight(owner))
		{
			AiCrew.note(owner, "Склад міняємо не в бою і не в поході. Спершу закінчимо.");
			return;
		}
		AiCrew.note(owner, "Склад бригади: " + title + ". Збираю людей...");
		ThreadPool.execute(() ->
		{
			try
			{
				synchronized (AiCrewPack.class)
				{
					if (!AiSpoilTrip.active(owner))
					{
						change(owner, pack, people);
					}
				}
			}
			catch (Exception e)
			{
				LOGGER.log(Level.WARNING, "AiCrewPack: the pack " + pack + " of " + owner.getName() + " failed", e);
				AiCrew.note(owner, "Не вдалося зібрати пак, спробуй ще раз.");
			}
		});
	}

	/** One change at a time: the bench is one for everybody. */
	private static synchronized void change(Player owner, String pack, List<String> team)
	{
		final String captain = owner.getName();
		final boolean hunting = AiCompanion.picker(captain) != null;
		for (AiBot bot : AiCrew.crew(owner))
		{
			if (AiCompanion.crew(bot.getName()) && !team.contains(bot.getName()))
			{
				bench(bot);
			}
		}
		final List<String> missing = new ArrayList<>();
		final List<String> came = new ArrayList<>();
		for (String name : team)
		{
			if (AiCrewWolf.away(captain, name))
			{
				missing.add(AiCompanion.title(name) + " (ще здобуває вовка)");
				continue;
			}
			if (AiCrewProf.away(captain, name))
			{
				missing.add(AiCompanion.title(name) + " (ще проходить профу)");
				continue;
			}
			if (AiCrewQuest.away(captain, name))
			{
				missing.add(AiCompanion.title(name) + " (ще на квесті)");
				continue;
			}
			final String serves = AiCompanion.owner(name);
			if (captain.equalsIgnoreCase(serves) && (AiBotManager.getInstance().getBot(name) != null))
			{
				continue;
			}
			if ((serves != null) && !captain.equalsIgnoreCase(serves) && (World.getPlayer(serves) != null))
			{
				missing.add(AiCompanion.title(name) + " (служить " + serves + ")");
				continue;
			}
			final AiBot bot = enter(name, owner);
			if ((bot == null) || !AiCompanionService.takeOwner(bot, bot.getPlayer(), captain))
			{
				missing.add(AiCompanion.title(name));
				continue;
			}
			if (bot.getPlayer().getLevel() > (owner.getLevel() + 5))
			{
				// shortcut: one body for all the captain's heroes, nobody goes back to the first level; a body per hero when he plays several.
				AiCrew.note(owner, AiCompanion.title(name) + " уже " + bot.getPlayer().getLevel() + " рівня: виріс з іншим твоїм героєм.");
			}
			bot.getQuest().errandReset(); // Another hero may have sent him for a quest.
			AiCompanionService.roundNow(bot);
			came.add(name);
		}
		AiCrewLife.pack(captain, pack, team);
		if (Pack.WOLF.name().equals(pack))
		{
			AiCrewWolf.wish(captain, Pack.WOLF.lead);
		}
		AiCrew.gather(owner);
		AiCompanion.setPack(captain, hunting ? lead(captain) : "");
		if (!missing.isEmpty())
		{
			AiCrew.note(owner, "Не прийшли: " + String.join(", ", missing) + ".");
		}
		if (came.isEmpty())
		{
			AiCrew.say(owner, null, "капитан поменял состав: теперь вы " + about(captain) + ". Прокомментируй", "Гаразд, так і граємо.");
			return;
		}
		AiCrew.note(owner, "До бригади йдуть: " + String.join(", ", came.stream().map(n -> AiCompanion.title(n) + " (" + job(n) + ")").toList()) + ".");
		// The new ones need a moment to come; the captain's levels and the gear - AiCompanionService.tick and #tick.
		ThreadPool.schedule(() -> AiCrew.say(owner, came.get(0), "капитан только что взял тебя в бригаду, теперь вы " + about(captain) + ". Поздоровайся со всеми в своём стиле", "Я з вами!"), 12_000);
	}

	/** To the bench: out of the party, home (he comes back from there, not into the middle of the monsters of today) and out of the world. */
	static void bench(AiBot bot)
	{
		bot.leaveParty();
		AiCompanionService.free(bot);
		AiBot.teleport(bot.getPlayer(), new Location(AiCompanion.HOME_X, AiCompanion.HOME_Y, AiCompanion.HOME_Z));
		AiBotManager.getInstance().despawnBot(bot.getName());
	}

	/** For the model: who the captain's people are now. */
	static String about(String owner)
	{
		return "пак «" + title(owner) + "»: " + String.join(", ", people(owner).stream().map(n -> n + " (" + job(n) + ")").toList());
	}

	static AiBot enter(String name, Player owner)
	{
		final Member m = member(name);
		if (m == null)
		{
			return AiBotManager.ensureCrew(name);
		}
		seed(m);
		final Location at = owner.isInsideZone(ZoneId.PEACE) ? new Location(owner.getX(), owner.getY(), owner.getZ()) : new Location(AiCompanion.HOME_X, AiCompanion.HOME_Y, AiCompanion.HOME_Z);
		return AiCompanionBody.ensure(m.name(), m.female(), m.base(), m.calling(), at);
	}

	/** The character of a new one is ours, not drawn: written before the bot reads it. A known one keeps what he lived through. */
	private static void seed(Member m)
	{
		final Path file = AiPersona.DIR.resolve(m.name().toLowerCase(Locale.ROOT) + ".json");
		if (Files.exists(file))
		{
			return;
		}
		try
		{
			Files.createDirectories(file.getParent());
			Files.writeString(file, persona(m), StandardCharsets.UTF_8);
		}
		catch (Exception e)
		{
			LOGGER.warning("AiCrewPack: cannot write " + file + " (" + e + ") - " + m.name() + " gets a drawn character");
		}
	}

	/** Pure (test). */
	static String persona(Member m)
	{
		final double[] t = m.traits();
		return "{\"name\": " + AiLlm.jsonString(m.name()) + ", \"race\": \"" + AiNames.raceOf(m.base()) + "\", \"female\": " + m.female() + ", \"traits\": {\"aggression\": " + t[0] + ", \"greed\": " + t[1] + ", \"sociability\": " + t[2] + ", \"bravery\": " + t[3] + ", \"honor\": " + t[4] + ", \"curiosity\": " + t[5] + ", \"swearing\": 1}, \"bio\": " + AiLlm.jsonString(m.bio()) + ", \"motto\": " + AiLlm.jsonString(m.motto()) + ", \"speech\": " + AiLlm.jsonString(m.speech()) + "}";
	}

	// ---------------------------------------------------------------- the tick (1 s): the gear of a new one, the arrows

	static void tick(Player owner, AiCrew.Team crew, long now)
	{
		if ((now - crew.packLookAt) < LOOK_MS)
		{
			return;
		}
		crew.packLookAt = now;
		final List<String> team = people(owner.getName());
		for (String name : AiCrewBuild.all()) // Who is not in the pack rests out of the world: free, he would outgrow the captain.
		{
			final AiBot bot = team.contains(name) || AiCrewWolf.away(owner.getName(), name) || AiCrewProf.away(owner.getName(), name) || AiCrewQuest.away(owner.getName(), name) ? null : AiBotManager.getInstance().getBot(name);
			if ((bot != null) && bot.isSpawned() && (AiCompanion.owner(name) == null))
			{
				bench(bot);
			}
		}
		for (AiBot bot : AiCrew.crew(owner))
		{
			final Player p = bot.getPlayer();
			if (p.isDead() || p.isInCombat() || AiSocial.handsLocked(p))
			{
				continue;
			}
			arrows(owner, crew, bot, p);
			AiCrewSmith.wolf(p);
		}
		AiCrewWolf.tick(owner, now);
		AiCrewProf.errands(owner);
		AiCrewQuest.tick(owner, now);
		AiCrewProf.tick(owner, now);
		AiCrewTactics.tick(owner, crew, now);
		AiStore.tick(owner, now);
		AiCrewGear.tick(owner, now);
	}

	/** An archer without arrows is nobody: he buys them in a town (AiCrewGear), warns once in the field. */
	private static void arrows(Player owner, AiCrew.Team team, AiBot bot, Player p)
	{
		final Item bow = p.getInventory().getItems().stream().filter(i -> i.getItemType() == WeaponType.BOW).max(java.util.Comparator.comparing(Item::isEquipped)).orElse(null);
		if ((bow == null) || (AiData.getGear(bow.getId()) == null))
		{
			return;
		}
		int count = AiCrewGear.quiver(p, bow);
		if (count == 0)
		{
			final boolean got = AiCrewGear.borrow(owner, p, AiBrain.arrowFor(AiData.getGear(bow.getId()).grade()));
			count = AiCrewGear.quiver(p, bow);
			if (got != bow.isEquipped())
			{
				bot.equipBestNow(); // The dagger (#bowman) until there are arrows, then the bow again.
			}
		}
		if (count >= FEW_ARROWS)
		{
			team.fewArrows.remove(bot.getName());
		}
		else if (!p.isInsideZone(ZoneId.PEACE) && team.fewArrows.add(bot.getName()) && (team.fewArrows.size() == 1)) // One speaks for all the archers.
		{
			AiCrew.say(owner, bot.getName(), "у тебя самого в колчане осталось стрел: " + count + ". Ты покупаешь их в городе за свои. Скажи капитану, что стрелы кончаются у тебя (не у него)", "Капітане, лишилось " + count + " стріл, треба в місто.");
		}
	}

	// ---------------------------------------------------------------- the manner of the pack

	/** AiCompanion.packTarget, {@link AiCrewTactics.Opening#FRONT}: the shooters and mages wait until the front man has met the monster, or it already runs at somebody. */
	static boolean waits(AiBot bot, Player owner, AiBot front, Creature m)
	{
		return (AiCrewTactics.of(owner.getName()).opening() == AiCrewTactics.Opening.FRONT) && AiTactics.ranged(bot.getPlayer()) && (AiBot.victimOf(m) == null) && (front.getPlayer().calculateDistance3D(m) > 250) && !AiTactics.ranged(front.getPlayer());
	}

	/**
	 * AiCompanion.packTarget of the front man, {@link AiCrewTactics.Opening#PETS}: the wolves and the servitors go first, the people hold until the
	 * monster has turned to a pet ({@value #PETS_MS} ms at most).
	 * @return {@code true} - hold
	 */
	static boolean petsFirst(Player owner, AiCrew.Team team, Creature m)
	{
		if ((AiCrewTactics.of(owner.getName()).opening() != AiCrewTactics.Opening.PETS) || (AiBot.victimOf(m) != null))
		{
			return false;
		}
		final long now = System.currentTimeMillis();
		if (team.petPrey != m)
		{
			team.petPrey = m;
			team.petAt = now;
		}
		if ((now - team.petAt) > PETS_MS)
		{
			return false;
		}
		boolean sent = false;
		for (AiBot b : AiCrew.near(owner, AiCrewFight.FAR_TARGET))
		{
			final Summon pet = b.getPlayer().getSummon();
			if ((pet != null) && !pet.isDead() && (pet.getCurrentHpPercent() > 50) && (pet.calculateDistance3D(m) <= CROWD_RANGE))
			{
				AiTactics.petAttack(b, b.getPlayer(), m);
				sent = true;
			}
		}
		return sent;
	}

	/** The monster the pets run at now, {@code null} - none: the front man does not change his mind meanwhile. */
	static Monster petPrey(AiCrew.Team team)
	{
		return (team.petPrey instanceof Monster m) && !m.isAlikeDead() && (AiBot.victimOf(m) == null) && ((System.currentTimeMillis() - team.petAt) <= PETS_MS) ? m : null;
	}

	/** Pure (test): how many monsters make a crowd by his level. */
	static int crowd(int level, AiCrew.Stance stance)
	{
		return pace(level < 20 ? 2 : level < 40 ? 3 : level < 61 ? 4 : 5, stance);
	}

	/** Pure: more of them at the hard pace, fewer at the careful one. */
	private static int pace(int usual, AiCrew.Stance stance)
	{
		return Math.max(2, usual + (stance == AiCrew.Stance.HARD ? 1 : stance == AiCrew.Stance.CAREFUL ? -1 : 0));
	}

	/** The front man is gathering a crowd: the captain's autobattle does not touch it. */
	static boolean gathering(AiCrew.Team team)
	{
		return team.crowdAt > 0;
	}

	/** AiGoals.leaderTick of the crowd farm: the front man hits one monster after another, then all beat them together. @return {@code true} = taken */
	static boolean crowdTick(AiBot bot, Player me, Player owner, AiCrew.Team team)
	{
		final AiCrewTactics.Tactic tactic = AiCrewTactics.of(owner.getName());
		if ((tactic.opening() != AiCrewTactics.Opening.CROWD) || team.spread)
		{
			team.crowdAt = 0;
			return false;
		}
		final AiBot front = AiBotManager.getInstance().getBot(AiCompanion.picker(owner.getName()));
		if ((front == null) || (front.getPlayer() == null) || front.getPlayer().isDead() || (team.puller != null) || (team.retreatUntil > 0) || (team.trip != null) || AiCrewFight.holds(owner))
		{
			team.crowdAt = 0;
			return false;
		}
		final Player tank = front.getPlayer();
		final List<Monster> on = World.getVisibleObjectsInRange(tank, Monster.class, CROWD_RANGE, m -> !m.isAlikeDead() && AiCrewFight.ours(AiBot.victimOf(m), owner));
		final long now = System.currentTimeMillis();
		if (team.crowdAt == BEATING)
		{
			if (!on.isEmpty())
			{
				return false;
			}
			team.crowdAt = 0;
		}
		if (team.crowdAt == 0)
		{
			if (!on.isEmpty() || (tank.calculateDistance3D(owner) > CROWD_RANGE) || AiCrew.near(owner, AiCrewFight.FAR_TARGET).stream().anyMatch(b -> b.getGoals().isAssistResting() || AiCrew.tired(b.getPlayer(), owner.getName())))
			{
				return false;
			}
			team.crowdAt = now;
		}
		final boolean enough = (on.size() >= (tactic.crowd() > 0 ? pace(tactic.crowd(), team.stance) : crowd(owner.getLevel(), team.stance))) || ((now - team.crowdAt) > CROWD_MS) || (tank.getCurrentHp() < (tank.getMaxHp() * 0.55)) || on.stream().anyMatch(m -> AiBot.victimOf(m) != tank);
		if (enough)
		{
			team.crowdAt = on.isEmpty() ? 0 : BEATING;
			return false;
		}
		if (bot != front)
		{
			bot.setHunting(false);
			if (me.calculateDistance3D(owner) > 300)
			{
				bot.go(owner.getX(), owner.getY(), owner.getZ(), 200, "ждёт, пока " + front.getName() + " соберёт толпу");
			}
			return true;
		}
		final Monster next = (tank.getTarget() instanceof Monster m) && !m.isAlikeDead() && (AiBot.victimOf(m) == null) ? m : AiCrewFight.fresh(bot, owner, team, CROWD_RANGE);
		if (next == null)
		{
			team.crowdAt = on.isEmpty() ? 0 : BEATING;
			return false;
		}
		return !AiCrewFight.stuck(owner, tank, next) && AiCrewFight.beat(bot, next);
	}
}
