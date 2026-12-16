const header = document.querySelector("header");
const menu = document.querySelector(".menu");
const links = [...document.querySelectorAll("nav a")];
const sections = links.map(link => document.querySelector(link.hash));

function setMenu(open) {
  menu.setAttribute("aria-expanded", String(open));
}

menu.addEventListener("click", () => {
  setMenu(menu.getAttribute("aria-expanded") !== "true");
});
document.addEventListener("click", event => {
  if (!menu.contains(event.target)) setMenu(false);
});
document.addEventListener("keydown", event => {
  if (event.key === "Escape" && menu.getAttribute("aria-expanded") === "true") {
    setMenu(false);
    menu.focus();
  }
});
header.addEventListener("focusout", event => {
  if (!header.contains(event.relatedTarget)) setMenu(false);
});
matchMedia("(max-width: 880px)").addEventListener("change", () => setMenu(false));

function updateHeader() {
  header.classList.toggle("scrolled", scrollY > 8);
  const atBottom = scrollY + innerHeight >= document.documentElement.scrollHeight - 2;
  const current = atBottom ? links.length - 1 :
    sections.findLastIndex(section => section.getBoundingClientRect().top <= header.offsetHeight + 20);
  links.forEach((link, index) => {
    if (index === current) link.setAttribute("aria-current", "location");
    else link.removeAttribute("aria-current");
  });
}

window.addEventListener("scroll", updateHeader, { passive: true });
window.addEventListener("resize", updateHeader);
updateHeader();

document.querySelectorAll(".highlights a").forEach(link => {
  const guide = document.querySelector(link.hash);
  if (location.hash === link.hash) guide.open = true;
  link.addEventListener("click", () => { guide.open = true; });
});

// Les captures viennent du mode démo de l’application.
const slides = [
  ["01-accueil", "Accueil"],
  ["03-suivi", "Suivi"],
  ["04-carnet", "Carnet médical"],
  ["02-accueil-bas", "Prises du jour"],
  ["05-humeur", "Humeur"],
  ["06-sommeil", "Sommeil"],
  ["06b-sommeil-liste", "Historique des nuits"],
  ["07-medicament", "Médicament"],
  ["08-soignant", "Fiche du soignant"],
  ["10-menu-profil", "Profils de famille"],
  ["11-filou-carnet", "Carnet de Filou"],
  ["12-grossesse", "Suivi de grossesse"],
  ["13-accueil-sombre", "Thème sombre"],
];
const gallery = document.querySelector("dialog");
const screenshot = gallery.querySelector("img");
const caption = gallery.querySelector("figcaption");
let currentSlide = 0;

function showSlide(index) {
  currentSlide = (index + slides.length) % slides.length;
  const [file, title] = slides[currentSlide];
  screenshot.src = `captures/${file}.png`;
  screenshot.alt = `Écran « ${title} » du mode démo`;
  caption.textContent = `${title} · ${currentSlide + 1} / ${slides.length}`;
}

document.querySelectorAll("[data-slide]").forEach(link => {
  link.addEventListener("click", event => {
    if (!gallery.showModal || event.ctrlKey || event.metaKey || event.shiftKey) return;
    event.preventDefault();
    showSlide(Number(link.dataset.slide));
    gallery.showModal();
  });
});
gallery.querySelector(".prev").addEventListener("click", () => showSlide(currentSlide - 1));
gallery.querySelector(".next").addEventListener("click", () => showSlide(currentSlide + 1));
gallery.querySelector(".close").addEventListener("click", () => gallery.close());
gallery.addEventListener("click", event => {
  if (event.target === gallery) gallery.close();
});
gallery.addEventListener("keydown", event => {
  if (event.key === "ArrowLeft") showSlide(currentSlide - 1);
  if (event.key === "ArrowRight") showSlide(currentSlide + 1);
});

let startX;
screenshot.addEventListener("pointerdown", event => {
  if (event.pointerType === "touch") startX = event.clientX;
});
screenshot.addEventListener("pointercancel", () => { startX = undefined; });
screenshot.addEventListener("pointerup", event => {
  const offset = event.clientX - startX;
  if (Math.abs(offset) > 45) showSlide(currentSlide - Math.sign(offset));
  startX = undefined;
});
