# BikeRoute wireless receiver integration

BikeRoute's wireless Android Auto receiver is built from Open Headunit, an AGPL-3.0 project:
https://github.com/andreknieriem/open-headunit

Pinned upstream source commit:
34708a4cfc5680f51b08b505bce543479460ed97

The CI integration script copies BikeRoute's dashboard/navigation source into the Open Headunit Android application, keeps Open Headunit's native Bluetooth/Wi-Fi Android Auto receiver and projection engine, and changes the resulting application ID to com.emperorunknown.bikeroute.

Open Headunit remains Copyright its respective contributors and is distributed under AGPL-3.0. Its license is included in the upstream source checkout used for each build. BikeRoute-specific source remains in this repository.
