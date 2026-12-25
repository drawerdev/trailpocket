#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Writes app/src/main/assets/maps/world.tsv from the directory pages of a Mapsforge mirror.

Only the listing pages are read, one second apart; no map is downloaded.

One line per map: relative path, size in MB, ISO 3166-1 alpha-2 country code (empty when the
map is not of one country), English name. A country that only has regional maps also gets a
line whose path ends in "/" (size 0) to give the country an English name.
"""
import os
import re
import sys
import time
import urllib.request

BASE = "https://ftp-stud.hs-esslingen.de/pub/Mirrors/download.mapsforge.org/maps/v5/"
AGENT = "map-list-builder/1.0"
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                   "..", "..", "app", "src", "main", "assets", "maps", "world.tsv")

ROW = re.compile(r'<tr>.*?<a href="([^"?/][^"?]*)">.*?</a></td><td[^>]*>[^<]*</td>'
                 r'<td[^>]*>\s*([^<]*?)\s*</td>')

# Path below the continent (without ".map") -> country code. A folder name stands for every map
# in it. An empty code means the map is not of one country.
COUNTRIES = """
algeria=DZ angola=AO benin=BJ botswana=BW burkina-faso=BF burundi=BI cameroon=CM
canary-islands= cape-verde=CV central-african-republic=CF chad=TD comores=KM
congo-brazzaville=CG congo-democratic-republic=CD djibouti=DJ egypt=EG equatorial-guinea=GQ
eritrea=ER ethiopia=ET gabon=GA ghana=GH guinea-bissau=GW guinea=GN ivory-coast=CI kenya=KE
lesotho=LS liberia=LR libya=LY madagascar=MG malawi=MW mali=ML mauritania=MR mauritius=MU
morocco=MA mozambique=MZ namibia=NA niger=NE nigeria=NG rwanda=RW
saint-helena-ascension-and-tristan-da-cunha=SH sao-tome-and-principe=ST senegal-and-gambia=
seychelles=SC sierra-leone=SL somalia=SO south-africa-and-lesotho= south-sudan=SS sudan=SD
swaziland=SZ tanzania=TZ togo=TG tunisia=TN uganda=UG zambia=ZM zimbabwe=ZW

afghanistan=AF armenia=AM azerbaijan=AZ bangladesh=BD bhutan=BT cambodia=KH china=CN
east-timor=TL gcc-states= india=IN indonesia=ID iran=IR iraq=IQ israel-and-palestine=
japan=JP jordan=JO kazakhstan=KZ kyrgyzstan=KG laos=LA lebanon=LB malaysia-singapore-brunei=
maldives=MV mongolia=MN myanmar=MM nepal=NP north-korea=KP pakistan=PK philippines=PH
south-korea=KR sri-lanka=LK syria=SY taiwan=TW tajikistan=TJ thailand=TH turkmenistan=TM
uzbekistan=UZ vietnam=VN yemen=YE

american-oceania-1= american-oceania-2= american-oceania-3= australia=AU cook-islands=CK
fiji-1=FJ fiji-2=FJ ile-de-clipperton= kiribati-1=KI kiribati-2=KI kiribati-3=KI
marshall-islands=MH micronesia=FM nauru=NR new-caledonia=NC new-zealand-1=NZ niue=NU palau=PW
papua-new-guinea=PG pitcairn-islands=PN polynesie-francaise=PF samoa=WS solomon-islands=SB
tokelau=TK tonga=TO tuvalu-1=TV tuvalu-2=TV vanuatu=VU wallis-et-futuna=WF

bahamas=BS belize=BZ costa-rica=CR cuba=CU el-salvador=SV guatemala=GT haiti-and-domrep=
honduras=HN jamaica=JM nicaragua=NI panama=PA

albania=AL andorra=AD austria=AT azores=PT belarus=BY belgium=BE bosnia-herzegovina=BA
bulgaria=BG croatia=HR cyprus=CY czech-republic=CZ denmark=DK estonia=EE faroe-islands=FO
finland=FI france=FR georgia=GE germany=DE great-britain=GB greece=GR guernsey-jersey=
hungary=HU iceland=IS ireland-and-northern-ireland= isle-of-man=IM italy=IT kosovo=XK
latvia=LV liechtenstein=LI lithuania=LT luxembourg=LU macedonia=MK malta=MT moldova=MD
monaco=MC montenegro=ME netherlands=NL norway=NO poland=PL portugal=PT romania=RO serbia=RS
slovakia=SK slovenia=SI spain=ES sweden=SE switzerland=CH turkey=TR ukraine=UA
united-kingdom=GB

greenland=GL mexico=MX canada=CA us=US us-midwest=US us-northeast=US us-south=US us-west=US

argentina=AR bolivia=BO brazil=BR chile=CL colombia=CO ecuador=EC guyana=GY paraguay=PY peru=PE
suriname=SR uruguay=UY venezuela=VE

central-fed-district=RU crimean-fed-district= far-eastern-fed-district-2=RU kaliningrad=RU
north-caucasus-fed-district=RU northwestern-fed-district=RU siberian-fed-district=RU
south-fed-district=RU ural-fed-district=RU volga-fed-district=RU

world=
"""

# Names that a file name does not give by capitalising its words.
NAMES = {
    "comores": "Comoros",
    "congo-brazzaville": "Congo (Brazzaville)",
    "congo-democratic-republic": "Democratic Republic of the Congo",
    "ivory-coast": "Ivory Coast",
    "gcc-states": "GCC States",
    "sao-tome-and-principe": "Sao Tome and Principe",
    "guinea-bissau": "Guinea-Bissau",
    "american-oceania-1": "American Oceania (part 1)",
    "american-oceania-2": "American Oceania (part 2)",
    "american-oceania-3": "American Oceania (part 3)",
    "fiji-1": "Fiji (part 1)",
    "fiji-2": "Fiji (part 2)",
    "kiribati-1": "Kiribati (part 1)",
    "kiribati-2": "Kiribati (part 2)",
    "kiribati-3": "Kiribati (part 3)",
    "tuvalu-1": "Tuvalu (part 1)",
    "tuvalu-2": "Tuvalu (part 2)",
    "new-zealand-1": "New Zealand",
    "alaska-1": "Alaska",
    "far-eastern-fed-district-2": "Far Eastern Federal District",
    "ile-de-clipperton": "Clipperton Island",
    "polynesie-francaise": "French Polynesia",
    "wallis-et-futuna": "Wallis and Futuna",
    "haiti-and-domrep": "Haiti and Dominican Republic",
    "bosnia-herzegovina": "Bosnia and Herzegovina",
    "guernsey-jersey": "Guernsey and Jersey",
    "isle-of-man": "Isle of Man",
    "ireland-and-northern-ireland": "Ireland and Northern Ireland",
    "us": "United States",
    "us-midwest": "US Midwest",
    "us-northeast": "US Northeast",
    "us-south": "US South",
    "us-west": "US West",
    "us-virgin-islands": "US Virgin Islands",
    "district-of-columbia": "District of Columbia",
    "central-fed-district": "Central Federal District",
    "crimean-fed-district": "Crimea",
    "north-caucasus-fed-district": "North Caucasus Federal District",
    "northwestern-fed-district": "Northwestern Federal District",
    "siberian-fed-district": "Siberian Federal District",
    "south-fed-district": "Southern Federal District",
    "ural-fed-district": "Ural Federal District",
    "volga-fed-district": "Volga Federal District",
    "inner-mongolia": "Inner Mongolia",
    "baden-wuerttemberg": "Baden-W\u00fcrttemberg",
    "bayern": "Bavaria",
    "hessen": "Hesse",
    "mecklenburg-vorpommern": "Mecklenburg-Vorpommern",
    "niedersachsen": "Lower Saxony",
    "nordrhein-westfalen": "North Rhine-Westphalia",
    "rheinland-pfalz": "Rhineland-Palatinate",
    "sachsen": "Saxony",
    "sachsen-anhalt": "Saxony-Anhalt",
    "schleswig-holstein": "Schleswig-Holstein",
    "thueringen": "Thuringia",
    "champagne-ardenne": "Champagne-Ardenne",
    "franche-comte": "Franche-Comt\u00e9",
    "ile-de-france": "\u00cele-de-France",
    "languedoc-roussillon": "Languedoc-Roussillon",
    "midi-pyrenees": "Midi-Pyr\u00e9n\u00e9es",
    "nord-pas-de-calais": "Nord-Pas-de-Calais",
    "pays-de-la-loire": "Pays de la Loire",
    "poitou-charentes": "Poitou-Charentes",
    "provence-alpes-cote-d-azur": "Provence-Alpes-C\u00f4te d'Azur",
    "rhone-alpes": "Rh\u00f4ne-Alpes",
    "basse-normandie": "Basse-Normandie",
    "haute-normandie": "Haute-Normandie",
    "nord-est": "Northeast",
    "nord-ovest": "Northwest",
    "sud": "South",
    "centro": "Centre",
    "isole": "Islands",
    "noord-brabant": "North Brabant",
    "noord-holland": "North Holland",
    "zuid-holland": "South Holland",
    "castilla-la-mancha": "Castilla-La Mancha",
    "castilla-y-leon": "Castilla y Le\u00f3n",
    "islas-baleares": "Balearic Islands",
    "la-rioja": "La Rioja",
    "pais-vasco": "Basque Country",
    "cataluna": "Catalonia",
}

# Countries that have several maps and none of the whole country.
COUNTRY_NAMES = {
    "CA": "Canada",
    "CN": "China",
    "FJ": "Fiji",
    "GB": "United Kingdom",
    "KI": "Kiribati",
    "PT": "Portugal",
    "RU": "Russia",
    "TV": "Tuvalu",
    "US": "United States",
}

LOWER_WORDS = ("and", "of", "da", "de", "et", "y")


def english_name(stem):
    if stem in NAMES:
        return NAMES[stem]
    words = stem.split("-")
    return " ".join(w if i and w in LOWER_WORDS else w.capitalize() for i, w in enumerate(words))


def country_table():
    table = {}
    for item in COUNTRIES.split():
        key, code = item.split("=", 1)
        table[key] = code
    return table


def size_mb(text):
    units = {"K": 1.0 / 1024, "M": 1.0, "G": 1024.0}
    return max(1, int(round(float(text[:-1]) * units[text[-1]])))


def read_listing(folder):
    request = urllib.request.Request(BASE + folder, headers={"User-Agent": AGENT})
    with urllib.request.urlopen(request, timeout=60) as response:
        return ROW.findall(response.read().decode("utf-8"))


def crawl():
    maps = []
    folders = [""]
    while folders:
        folder = folders.pop(0)
        for href, size in read_listing(folder):
            if href.endswith("/"):
                folders.append(folder + href)
            elif href.endswith(".map"):
                maps.append((folder + href, size_mb(size)))
        time.sleep(1)
    return maps


def build(maps):
    table = country_table()
    lines = []
    unknown = []
    groups = {}
    for path, mb in maps:
        parts = path[:-len(".map")].split("/")
        key = parts[1] if len(parts) > 1 else parts[0]
        if key not in table:
            unknown.append(path)
        code = table.get(key, "")
        if code:
            groups.setdefault((parts[0], code), []).append(path)
        lines.append((path, mb, code, english_name(parts[-1])))
    for (continent, code), paths in groups.items():
        whole = any(other.startswith(path[:-len(".map")] + "/")
                    for path in paths for other in paths)
        if len(paths) > 1 and not whole:
            name = COUNTRY_NAMES.get(code)
            if name is None:
                print("warning: no country name for " + code, file=sys.stderr)
            else:
                lines.append((continent + "/" + code.lower() + "/", 0, code, name))
    for path in unknown:
        print("warning: no country code for " + path, file=sys.stderr)
    return sorted(lines)


def main():
    lines = build(crawl())
    with open(OUT, "w", encoding="utf-8", newline="\n") as out:
        for line in lines:
            out.write("\t".join(str(field) for field in line) + "\n")
    print("%d lines, %d bytes" % (len(lines), os.path.getsize(OUT)))


if __name__ == "__main__":
    main()
