// All artwork is drawn in this panoramic viewBox. The right edge anchors the citadel on narrow screens.
export function Skyline() {
  return (
    <svg width="100%" height="100%" viewBox="0 0 1100 180" preserveAspectRatio="xMaxYMid slice" aria-hidden="true" focusable="false">
      <defs>
        <linearGradient id="aden-sky" x2="0" y2="1">
          <stop stopColor="#15344f" />
          <stop offset=".34" stopColor="#467e92" />
          <stop offset=".65" stopColor="#98b1ad" />
          <stop offset="1" stopColor="#233a51" />
        </linearGradient>
        <radialGradient id="aden-aurora" gradientUnits="userSpaceOnUse" cx="850" cy="91" r="256" gradientTransform="translate(0 46) scale(1 .5)">
          <stop stopColor="#fff7be" />
          <stop offset=".26" stopColor="#fcd994" />
          <stop offset=".47" stopColor="#e7a66e" stopOpacity=".83" />
          <stop offset=".72" stopColor="#d39b83" stopOpacity=".45" />
          <stop offset="1" stopColor="#7aa0ad" stopOpacity="0" />
        </radialGradient>
        <radialGradient id="aden-bloom">
          <stop stopColor="#fff9db" />
          <stop offset=".38" stopColor="#fff6c4" stopOpacity=".88" />
          <stop offset=".63" stopColor="#ffce82" stopOpacity=".46" />
          <stop offset="1" stopColor="#ffcf85" stopOpacity="0" />
        </radialGradient>
        <linearGradient id="aden-haze" x2="0" y2="1">
          <stop stopColor="#46667d" />
          <stop offset="1" stopColor="#9fb5b2" />
        </linearGradient>
        <linearGradient id="aden-fog" x2="0" y2="1">
          <stop stopColor="#89aab2" stopOpacity="0" />
          <stop offset=".6" stopColor="#92b1b8" stopOpacity=".8" />
          <stop offset="1" stopColor="#466879" stopOpacity=".15" />
        </linearGradient>
        <linearGradient id="aden-fade">
          <stop stopColor="#101924" offset=".41" />
          <stop stopColor="#101924" offset=".51" stopOpacity=".92" />
          <stop stopColor="#101924" offset=".64" stopOpacity=".42" />
          <stop stopColor="#101924" offset=".755" stopOpacity="0" />
        </linearGradient>
        <linearGradient id="aden-shadow" x2="0" y2="1">
          <stop stopColor="#101924" stopOpacity="0" />
          <stop offset=".74" stopColor="#101924" stopOpacity=".26" />
          <stop offset="1" stopColor="#101924" stopOpacity=".95" />
        </linearGradient>
        <linearGradient id="aden-stone">
          <stop stopColor="#976d56" />
          <stop offset=".18" stopColor="#5c5360" />
          <stop offset=".54" stopColor="#243449" />
          <stop offset="1" stopColor="#172a40" />
        </linearGradient>
        <path id="aden-star" d="M0-3 .6-.6 3 0 .6.6 0 3-.6.6-3 0-.6-.6Z" fill="#ffefc9" />
        <g id="aden-turret">
          <path fill="url(#aden-stone)" d="M-6 0H6V8L5 10V58H-5V10L-6 8Z" />
          <path fill="#192941" d="M0-28C-1-19-3-7-8 0h16C3-7 1-19 0-28M-7 1h14v2H-7zM-6 8h12v1h-12z" />
          <path fill="#ddac76" d="M0-28C-1-19-3-7-8 0h2q5-9 6-28M-7 1h5v1h-5zM-6 8h4v1h-4z" />
          <path fill="#ffdf93" d="M-4 7V4l.8-.8.8.8v3zM-.8 7V4L0 3.2.8 4v3zM2.5 7V4l.8-.8.8.8v3zM-3 18v-4l.8-1 .8 1v4zM1 29v-4l.8-1 .8 1v4z" />
        </g>
        <path id="aden-banner" fill="#f3b169" d="M0 0c6-4 11 3 20 0C13 6 6 2 0 5Z" />
        <path id="aden-pine" d="M0-32l-4 12 2-1-5 8 4-1-6 9 5-2-7 8H11L4-7l5 2-6-9 4 1-5-8 2 1Z" />
        <g id="aden-grove">
          <use href="#aden-pine" transform="translate(0 -2) scale(.55 .8)" />
          <use href="#aden-pine" transform="translate(8 -1) scale(.55 .65)" />
          <use href="#aden-pine" transform="translate(16) scale(.72 1.12)" />
          <use href="#aden-pine" transform="translate(25) scale(.5 .7)" />
          <use href="#aden-pine" transform="translate(31) scale(.4 .51)" />
        </g>
      </defs>

      <path fill="url(#aden-sky)" d="M0 0H1100V180H0Z" />
      <path fill="url(#aden-aurora)" d="M500 0H1100V180H500Z" />
      <circle cx="850" cy="86" r="74" fill="url(#aden-bloom)" />
      <circle cx="850" cy="86" r="30" fill="#fff9db" />
      <circle cx="850" cy="86" r="35" fill="none" stroke="#fff5be" strokeOpacity=".46" strokeWidth=".6" />
      <path fill="#eaf7f1" opacity=".74" d="M648 20h1v1h-1zM712 6h1v1h-1zM735 23h1v1h-1zM804 11h1v1h-1zM827 32h1v1h-1zM857 22h1v1h-1zM905 6h1v1h-1zM973 18h1v1h-1zM1005 6h1v1h-1zM1027 33h1v1h-1zM1074 21h1v1h-1z" />
      <use href="#aden-star" x="697" y="35" />
      <use href="#aden-star" x="778" y="18" />
      <use href="#aden-star" x="880" y="29" />
      <use href="#aden-star" x="1044" y="12" />

      {/* Strands of high cloud and pale reflected light. */}
      <path fill="#c6d8cf" opacity=".22" d="M629 41q18-8 50-9l-14 5 33-1 71 6-53 1-21-2-45 4zM1100 18l-38 11-28 2-30 10 44-5 12 1 40-5zM730 11l62 17-39-8 10 4zM897 45l69-15 28-10-12 8 45-7-61 13z" />
      <path fill="#ffe1a9" opacity=".65" d="M569 62l94-10 51 6 17-1 76 11-83-3-25-4zM727 72l64 1 39 7-76-5zM776 48l56 3 23 6-29-4zM899 66l84-14 43-2 35-9 39 2v5l-63 5-8 3-49 1z" />
      <path fill="#ffcf8d" opacity=".68" d="M760 87l61-6 19 3-30 1 51 3-39 1zM857 76l36-4 17 2-28 3zM851 98l28-3 9-4 50-1-36 6z" />
      <path fill="#26394a" d="M769 53q5-1 9 3 2-4 8-4-6 1-8 6-3-4-9-5m21 9q4-1 6 2 1-3 5-3-4 2-5 5-2-3-6-4m13-17q3 0 5 2 1-3 5-3-4 2-5 5-2-3-5-4m82 11q3-1 5 1 2-2 5-2-4 2-5 4-2-2-5-3" />

      {/* Light on the distant ridge remains visible through the valley fog. */}
      <path fill="url(#aden-haze)" d="M420 130l178-66 33 22 21-8 31 22 54-27 24 18 14-4 28 21 29-9 15 5 24-14 34 23 85-24 15-14 10 4 21-18 10 6 14-7 40 25v69H420Z" />
      <path fill="#f8d09d" opacity=".72" d="M737 73l24 18 14-4 28 21-18-7-10-11-12 7-9-6-3 3zM1036 61l-12 17-5-1-20 17 6-19 10 4zM871 90l-14 15-10-1z" />
      <path fill="#38546a" d="M420 90l202-42 13 16 19 5 10 12 25 2 36 25 25-7 27 6 49 23 28-17 21-5 15-13 18 6 19-9 54 19 27-6 10-11 23-5 39-29 20 16v104H420Z" />
      <path fill="#9bb4b7" opacity=".6" d="M622 48l13 16 19 5 10 12 25 2 36 25-23-10-20-11-18-1-20-13-3 2zM1080 60l-15 21-10 1-16 18-21-6 23-5z" />
      <path fill="url(#aden-fog)" d="M420 80h680v85H420Z" />
      <path fill="#f1d4ae" opacity=".56" d="M584 110l96 6 22-2 116 9-31-1-46 2-41-4zM785 124l57-5 13 2 62-7-34 7-52 3z" />

      {/* The western aqueduct, gate and main keep. */}
      <path fill="#21364a" fillRule="evenodd" d="M696 127H917V172H696ZM712 172v-15a14 19 0 0 1 28 0v15ZM745 172v-16a14 19 0 0 1 28 0v16ZM778 172v-16a14 19 0 0 1 28 0v16ZM811 172v-16a14 19 0 0 1 28 0v16ZM844 172v-16a14 19 0 0 1 28 0v16ZM877 172v-16a14 19 0 0 1 28 0v16Z" />
      <path stroke="#cd9d73" strokeWidth="1" d="M693 127H908" />
      <path stroke="#26394c" strokeWidth="3" strokeDasharray="3 3" d="M700 125H890" />
      <path stroke="#293b4e" strokeWidth="1.4" d="M742 127v-7m33 7v-7m33 7v-7m33 7v-7m33 7v-7" />
      <path stroke="#ffe198" strokeWidth="2.2" strokeLinecap="round" d="M742 120v.6m33-.6v.6m33-.6v.6m33-.6v.6m33-.6v.6" />
      <path fill="#866d62" d="M881 126V98h5V84l7 6v9h9V76l10 4V66l11 3 17-23 24 25h8V61l8 6v24h26v40Z" />
      <g opacity=".85">
        <use href="#aden-turret" transform="translate(892 90) scale(.58 .72)" />
        <use href="#aden-turret" transform="translate(908 69) scale(.77 .96)" />
        <use href="#aden-turret" transform="translate(920 77) scale(.63 .88)" />
        <use href="#aden-turret" transform="translate(970 67) scale(.84 .98)" />
        <use href="#aden-turret" transform="translate(993 81) scale(.75 .9)" />
      </g>
      <path fill="#1d2e43" d="M907.5 34h1v12h-1zM969.5 34h1v11h-1zM942 4h1v25h-1z" />
      <use href="#aden-banner" transform="translate(908 34) scale(.62)" />
      <use href="#aden-banner" transform="translate(970 34) scale(.76)" />
      <use href="#aden-banner" x="943" y="5" />
      <use href="#aden-turret" transform="translate(942 51) scale(1.85 1.5)" />
      <path fill="#242f41" d="M925 103V71l9-7h16l9 7v35z" />
      <path fill="#b68562" d="M928 71l6-7h16l3 3h-18zM926 77l8-5v22l-8 6z" />
      <path fill="#142436" d="M921 84l19-22 16 20h13v31h-49Z" />
      <path fill="#dfa968" d="M922 84l18-22-14 21zM935 91v-9l2-3 2 3v9zm7 0v-9l2-3 2 3v9z" />
      <use href="#aden-turret" transform="translate(924 82) scale(.95 1.21)" />
      <use href="#aden-turret" transform="translate(958 77) scale(1.14 1.31)" />
      <use href="#aden-turret" transform="translate(981 93) scale(.92 1.09)" />
      <path fill="#202f43" d="M886 106h15V92l11-9v12h15l16-8 15 9h20v5h14l14-13 15 20 15 9v35H883Z" />
      <path fill="#d19c68" d="M887 106h15V92l10-9-7 11v12l11-2v4l-16 2v-2h-13zm32-10h10l14-9-8 10z" />
      <path fill="#ffd58d" d="M905 97h2v4h-2zm7 2h2v4h-2zm6 0h2v4h-2zm26 0h2v4h-2zm7 0h2v4h-2zm22 6h2v4h-2zm6 0h2v4h-2zm20-1h2v4h-2zm7 0h2v4h-2z" />
      <use href="#aden-turret" transform="translate(881 111) scale(.66 .65)" />
      <use href="#aden-turret" transform="translate(896 107) scale(.8 .73)" />
      <use href="#aden-turret" transform="translate(1017 104) scale(.74 .88)" />
      <path fill="#142337" d="M876 127h7v-12h5v2h4v-2h4v2h4v-2h5v2h4v-2h7v-5h64v4h6v-2h5v2h5v-2h5v2h5v-2h8v7h12v-8h9v11l31 26H876Z" />
      <path fill="#f0be7c" d="M889 128v-5l2-3 2 3v5zm31-5v-4l1-2 1 2v4zm5 0v-4l1-2 1 2v4zm37-2v-4l1-2 1 2v4zm6 0v-4l1-2 1 2v4zm18 4v-4l1-2 1 2v4zm13 0v-4l1-2 1 2v4z" />
      <path fill="#132337" d="M420 156l94-19 66-14 71-15 47 17 21 5 19 19 50 16 14-2 28 4 15-15 21-8 7-11 11-3 35-3 11-9 17 1 16 9 12-2 23 4 26-9 25 2 51-31v88H420Z" />
      <path fill="#172a3f" d="M909 129l14-14h28l26 12 46 6 18 21-26-8-23-4-43 9-16-3-49 18z" />
      <path fill="#0e1c2d" d="M870 179l42-20 29-20 26 9 22-8 42 1 20-5 49 12v32z" />
      <path fill="#48596b" opacity=".75" d="M830 167l15-15 21-8 7-11 11-3 35-3-17 5-21 2-6 13-11 2-9 10zm64-12 13-17 10-2-7 6-7 1zM1035 130l22-13 6 3-13 3z" />
      <g fill="#132337">
        <use href="#aden-grove" transform="translate(665 124) scale(1.2 .92)" />
        <use href="#aden-grove" transform="translate(735 160) scale(1.4 1.04)" />
        <use href="#aden-grove" transform="translate(1032 129) scale(.96 .79)" />
        <use href="#aden-grove" transform="translate(1064 116) scale(1.4 1.34)" />
      </g>
      <path fill="url(#aden-shadow)" d="M420 127h680v53H420Z" />
      <path fill="url(#aden-fade)" d="M0 0H1100V180H0Z" />
    </svg>
  )
}
