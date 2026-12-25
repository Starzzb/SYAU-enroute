







        if ('ontouchstart' in document.documentElement) document.write("<script src='/assets/js/jquery.mobile.custom.min.js'>" + "<" + "/script>");
    












        $(function () {
       		           
        });
        
    









		var setting = {

			data: {

				key: {

					url: "notexists"

				},

				simpleData: {

					enable: true

				},

				key: {

					url: "notexists"

				}

			},

			view: {

				showTitle: false,

				nameIsHTML: true,

				fontCss: getFontCss,

				showIcon: false

			},

			edit: {

				enable: false

			}

		};

		function getFontCss(treeId, treeNode) {

			return (!!treeNode.highlight) ? {color: "#A60000", "font-weight": "bold"} : {color: "#333", "font-weight": "normal"};

		}



		

		var zNodes = [{"flagId":"202403111523777","flagType":"001","icon":"","iconOpen":"","id":"0","level":"","name":"<i class='ace-icon fa fa-check-square-o green' style='font-size: 17px;'><\/i> &nbsp;学科基础课(最低修读学分:35.5,通过学分:36.0,已修课程门数:13,已及格课程门数:13,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"-1","sfwc":"是","target":"ifra","title":"","url":"","yxxf":"36.0","zsxf":"35.5"},{"flagId":"202403111523787","flagType":"002","icon":"","iconOpen":"","id":"1","level":"","name":"<i class='ace-icon fa fa-check-square-o green' style='font-size: 17px;'><\/i> &nbsp;学科基础必修课(最低修读学分:27.5,通过学分:27.5,已修课程门数:9,已及格课程门数:9,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"0","sfwc":"是","target":"ifra","title":"","url":"","yxxf":"27.5","zsxf":"27.5"},{"flagId":"901090353","flagType":"kch","icon":"","iconOpen":"","id":"22","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901090353]会计学基础[2.5学分,2024-2025学年春](必修课,70.0(20250701))","opened":"","pId":"1","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901090530","flagType":"kch","icon":"","iconOpen":"","id":"23","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901090530]微观经济学[3学分,2024-2025学年春](必修课,91.0(20250701))","opened":"","pId":"1","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902040136","flagType":"kch","icon":"","iconOpen":"","id":"24","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902040136]线性代数[2学分,2024-2025学年春](必修课,89.0(20250701))","opened":"","pId":"1","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902041201","flagType":"kch","icon":"","iconOpen":"","id":"25","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902041201]高等数学（Ⅱ）[6.5学分,2024-2025学年秋](必修课,90.0(20250101))","opened":"","pId":"1","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901091501","flagType":"kch","icon":"","iconOpen":"","id":"26","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901091501]管理学[2.5学分,2025-2026学年春](必修课,75.0(20260701))","opened":"","pId":"1","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901111521","flagType":"kch","icon":"","iconOpen":"","id":"27","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901111521]测量学[2.5学分,2025-2026学年春](必修课,83.0(20260701))","opened":"","pId":"1","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901090531","flagType":"kch","icon":"","iconOpen":"","id":"28","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901090531]应用统计学[2.5学分,2025-2026学年秋](必修课,84.0(20260101))","opened":"","pId":"1","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901091103","flagType":"kch","icon":"","iconOpen":"","id":"29","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901091103]宏观经济学[2.5学分,2025-2026学年秋](必修课,90.0(20260101))","opened":"","pId":"1","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902041402","flagType":"kch","icon":"","iconOpen":"","id":"30","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902041402]概率论与数理统计[3.5学分,2024-2025学年春](必修课,84.0(20250701))","opened":"","pId":"1","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202403111523784","flagType":"002","icon":"","iconOpen":"","id":"2","level":"","name":"<i class='ace-icon fa fa-check-square-o green' style='font-size: 17px;'><\/i> &nbsp;学科基础限修课(最低修读学分:8,通过学分:8.5,已修课程门数:4,已及格课程门数:4,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"0","sfwc":"是","target":"ifra","title":"","url":"","yxxf":"8.5","zsxf":"8"},{"flagId":"901010216","flagType":"kch","icon":"","iconOpen":"","id":"31","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901010216]生态学基础[2学分,2024-2025学年秋](限修课,73.0(20250101))","opened":"","pId":"2","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901090542","flagType":"kch","icon":"","iconOpen":"","id":"32","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901090542]计量经济学[2.5学分,2025-2026学年春](限修课,83.0(20260701))","opened":"","pId":"2","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040337","flagType":"kch","icon":"","iconOpen":"","id":"33","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901040337]应用遥感技术[2学分,2025-2026学年春](限修课,90.0(20260701))","opened":"","pId":"2","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901042008","flagType":"kch","icon":"","iconOpen":"","id":"34","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901042008]土地法学[2学分,2026-2027学年秋]","opened":"","pId":"2","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901090103","flagType":"kch","icon":"","iconOpen":"","id":"35","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901090103]公共管理学[2学分,2025-2026学年秋](限修课,77.0(20260101))","opened":"","pId":"2","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202403111523788","flagType":"001","icon":"","iconOpen":"","id":"3","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;公共课(最低修读学分:0,通过学分:42.0,已修课程门数:24,已及格课程门数:24,未及格课程门数:0,必修课未修读:7)","opened":"","pId":"-1","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"42.0","zsxf":"0"},{"flagId":"202403111523792","flagType":"002","icon":"","iconOpen":"","id":"4","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;公共必修课(最低修读学分:42,通过学分:38.0,已修课程门数:20,已及格课程门数:20,未及格课程门数:0,必修课未修读:7)","opened":"","pId":"3","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"38.0","zsxf":"42"},{"flagId":"902010106","flagType":"kch","icon":"","iconOpen":"","id":"36","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902010106]大学外语Ⅱ[4学分,2024-2025学年春](必修课,85.0(20250701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901130604","flagType":"kch","icon":"","iconOpen":"","id":"37","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901130604]高级语言程序设计[3学分,2024-2025学年春](必修课,83.0(20250701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902020502","flagType":"kch","icon":"","iconOpen":"","id":"38","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902020502]中国近现代史纲要[3学分,2024-2025学年春](必修课,73.0(20250701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902031102","flagType":"kch","icon":"","iconOpen":"","id":"39","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902031102]体育Ⅱ[1学分,2024-2025学年春](必修课,87.0(20250701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903040301","flagType":"kch","icon":"","iconOpen":"","id":"40","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903040301]心理健康教育[2学分,2024-2025学年春](必修课,82.0(20250701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021202","flagType":"kch","icon":"","iconOpen":"","id":"41","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902021202]形势与政策Ⅱ[0.25学分,2024-2025学年春](必修课,81.0(20250701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902031101","flagType":"kch","icon":"","iconOpen":"","id":"42","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902031101]体育Ⅰ[1学分,2024-2025学年秋](必修课,85.0(20250101))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903040201","flagType":"kch","icon":"","iconOpen":"","id":"43","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903040201]军事理论[1学分,2024-2025学年秋](必修课,83.0(20250101))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021110","flagType":"kch","icon":"","iconOpen":"","id":"44","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902021110]思想道德与法治[3学分,2024-2025学年秋](必修课,83.0(20250101))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021201","flagType":"kch","icon":"","iconOpen":"","id":"45","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902021201]形势与政策Ⅰ[0.25学分,2024-2025学年秋](必修课,87.0(20250101))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902031104","flagType":"kch","icon":"","iconOpen":"","id":"46","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902031104]体育Ⅳ[1学分,2025-2026学年春](必修课,94.0(20260701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903081103","flagType":"kch","icon":"","iconOpen":"","id":"47","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903081103]创业基础Ⅰ[1学分,2025-2026学年春](必修课,91.0(20260701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021108","flagType":"kch","icon":"","iconOpen":"","id":"48","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902021108]毛泽东思想和中国特色社会主义理论体系概论[3学分,2025-2026学年春](必修课,80.0(20260701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021109","flagType":"kch","icon":"","iconOpen":"","id":"49","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902021109]习近平新时代中国特色社会主义思想概论[3学分,2025-2026学年春](必修课,80.0(20260701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021204","flagType":"kch","icon":"","iconOpen":"","id":"50","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902021204]形势与政策Ⅳ[0.25学分,2025-2026学年春](必修课,94.0(20260701))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902031103","flagType":"kch","icon":"","iconOpen":"","id":"51","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902031103]体育Ⅲ[1学分,2025-2026学年秋](必修课,90.0(20260101))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021111","flagType":"kch","icon":"","iconOpen":"","id":"52","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902021111]马克思主义基本原理[3学分,2025-2026学年秋](必修课,79.0(20260101))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021203","flagType":"kch","icon":"","iconOpen":"","id":"53","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902021203]形势与政策Ⅲ[0.25学分,2025-2026学年秋](必修课,95.0(20260101))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903081101","flagType":"kch","icon":"","iconOpen":"","id":"54","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903081101]职业发展与就业指导Ⅰ[1学分,2026-2027学年春]","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021206","flagType":"kch","icon":"","iconOpen":"","id":"55","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021206]形势与政策Ⅵ[0.25学分,2026-2027学年春]","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903081104","flagType":"kch","icon":"","iconOpen":"","id":"56","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903081104]创业基础Ⅱ[1学分,2026-2027学年秋]","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021205","flagType":"kch","icon":"","iconOpen":"","id":"57","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021205]形势与政策Ⅴ[0.25学分,2026-2027学年秋]","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021208","flagType":"kch","icon":"","iconOpen":"","id":"58","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021208]形势与政策Ⅷ[0.25学分,2027-2028学年春]","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903081102","flagType":"kch","icon":"","iconOpen":"","id":"59","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903081102]职业发展与就业指导Ⅱ[1学分,2027-2028学年秋]","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021207","flagType":"kch","icon":"","iconOpen":"","id":"60","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021207]形势与政策Ⅶ[0.25学分,2027-2028学年秋]","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902011101","flagType":"kch","icon":"","iconOpen":"","id":"61","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902011101]大学外语Ⅰ[3学分,2024-2025学年秋](必修课,87.0(20250101))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902011103","flagType":"kch","icon":"","iconOpen":"","id":"62","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[902011103]大学外语Ⅲ[4学分,2025-2026学年秋](必修课,87.0(20260101))","opened":"","pId":"4","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202408181128226","flagType":"001","icon":"","iconOpen":"","id":"5","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;通识选修课(最低修读学分:4,通过学分:4.0,已修课程门数:4,已及格课程门数:4,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"3","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"4.0","zsxf":"4"},{"flagId":"202408181128231","flagType":"002","icon":"","iconOpen":"","id":"6","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;党史教育(最低修读学分:2,通过学分:0.0,已修课程门数:0,已及格课程门数:0,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"5","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"0.0","zsxf":"2"},{"flagId":"902021101","flagType":"kch","icon":"","iconOpen":"","id":"63","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021101]中国共产党史[2学分]","opened":"","pId":"6","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021102","flagType":"kch","icon":"","iconOpen":"","id":"64","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021102]社会主义发展史[2学分]","opened":"","pId":"6","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021103","flagType":"kch","icon":"","iconOpen":"","id":"65","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021103]中华人民共和国史[2学分]","opened":"","pId":"6","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021105","flagType":"kch","icon":"","iconOpen":"","id":"66","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021105]音乐经典中的党史[2学分]","opened":"","pId":"6","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021104","flagType":"kch","icon":"","iconOpen":"","id":"67","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021104]改革开放史[2学分]","opened":"","pId":"6","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021106","flagType":"kch","icon":"","iconOpen":"","id":"68","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021106]美术经典中的党史[2学分]","opened":"","pId":"6","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902021107","flagType":"kch","icon":"","iconOpen":"","id":"69","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902021107]影视经典中的党史[2学分]","opened":"","pId":"6","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202408181128229","flagType":"002","icon":"","iconOpen":"","id":"7","level":"","name":"<i class='ace-icon fa fa-check-square-o green' style='font-size: 17px;'><\/i> &nbsp;美学与艺术(最低修读学分:2,通过学分:3.0,已修课程门数:3,已及格课程门数:3,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"5","sfwc":"是","target":"ifra","title":"","url":"","yxxf":"3.0","zsxf":"2"},{"flagId":"903031113","flagType":"kch","icon":"","iconOpen":"","id":"70","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031113]音乐理论基础[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031114","flagType":"kch","icon":"","iconOpen":"","id":"71","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031114]表演技巧[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031117","flagType":"kch","icon":"","iconOpen":"","id":"72","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031117]声乐与歌剧鉴赏[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031147","flagType":"kch","icon":"","iconOpen":"","id":"73","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031147]会声会影视频制作[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031217","flagType":"kch","icon":"","iconOpen":"","id":"74","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031217]摄影与摄像入门[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031107","flagType":"kch","icon":"","iconOpen":"","id":"75","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031107]PowerPoint演示文稿设计与制作[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031112","flagType":"kch","icon":"","iconOpen":"","id":"76","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031112]中国近现代音乐史[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031115","flagType":"kch","icon":"","iconOpen":"","id":"77","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031115]合唱与指挥[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031119","flagType":"kch","icon":"","iconOpen":"","id":"78","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031119]西方音乐鉴赏[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031255","flagType":"kch","icon":"","iconOpen":"","id":"79","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031255]影视视听语言[1.5学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031265","flagType":"kch","icon":"","iconOpen":"","id":"80","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031265]影视制作入门[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031269","flagType":"kch","icon":"","iconOpen":"","id":"81","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031269]“乐”坛漫步之基础乐理[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031298","flagType":"kch","icon":"","iconOpen":"","id":"82","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031298]影视鉴赏与文化研究[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031299","flagType":"kch","icon":"","iconOpen":"","id":"83","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031299]播音主持艺术[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031303","flagType":"kch","icon":"","iconOpen":"","id":"84","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031303]中国非遗与文创设计[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031305","flagType":"kch","icon":"","iconOpen":"","id":"85","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031305]走近 AI：开启智能时代的大门[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031306","flagType":"kch","icon":"","iconOpen":"","id":"86","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031306]中华文化艺术[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031307","flagType":"kch","icon":"","iconOpen":"","id":"87","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903031307]美的历程：美学导论[1学分](选修课,95.0(20260701))","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031308","flagType":"kch","icon":"","iconOpen":"","id":"88","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903031308]光影中国[1学分](选修课,89.0(20260701))","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031309","flagType":"kch","icon":"","iconOpen":"","id":"89","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903031309]沟通的艺术[1学分](选修课,95.0(20260701))","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031059","flagType":"kch","icon":"","iconOpen":"","id":"90","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031059]数码摄影[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031033","flagType":"kch","icon":"","iconOpen":"","id":"91","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031033]中国古代建筑欣赏[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031044","flagType":"kch","icon":"","iconOpen":"","id":"92","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031044]俄罗斯经典影视名著欣赏[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031034","flagType":"kch","icon":"","iconOpen":"","id":"93","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031034]中国古代美术欣赏[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031010","flagType":"kch","icon":"","iconOpen":"","id":"94","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031010]动漫与插图[1学分]","opened":"","pId":"7","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202408181128230","flagType":"002","icon":"","iconOpen":"","id":"8","level":"","name":"<i class='ace-icon fa fa-check-square-o green' style='font-size: 17px;'><\/i> &nbsp;耕读与文化(最低修读学分:0,通过学分:0.0,已修课程门数:0,已及格课程门数:0,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"5","sfwc":"是","target":"ifra","title":"","url":"","yxxf":"0.0","zsxf":"0"},{"flagId":"903031110","flagType":"kch","icon":"","iconOpen":"","id":"95","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031110]重新解读中国古代那点儿事[1.5学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031286","flagType":"kch","icon":"","iconOpen":"","id":"96","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031286]大国三农与乡村振兴[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031296","flagType":"kch","icon":"","iconOpen":"","id":"97","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031296]现代都市农业[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031289","flagType":"kch","icon":"","iconOpen":"","id":"98","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031289]中国农业与世界农业[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031294","flagType":"kch","icon":"","iconOpen":"","id":"99","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031294]耕读中国[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040143","flagType":"kch","icon":"","iconOpen":"","id":"100","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040143]环境与生态[2学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031284","flagType":"kch","icon":"","iconOpen":"","id":"101","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031284]中华文明与农业[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031188","flagType":"kch","icon":"","iconOpen":"","id":"102","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031188]世界八大未解迷案[1.5学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031205","flagType":"kch","icon":"","iconOpen":"","id":"103","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031205]法国文化赏析[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031272","flagType":"kch","icon":"","iconOpen":"","id":"104","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031272]俄罗斯文化赏析[1.5学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031293","flagType":"kch","icon":"","iconOpen":"","id":"105","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031293]倾谈三国[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031285","flagType":"kch","icon":"","iconOpen":"","id":"106","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031285]农业发展史[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031287","flagType":"kch","icon":"","iconOpen":"","id":"107","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031287]北迁精神—沈农简史[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031295","flagType":"kch","icon":"","iconOpen":"","id":"108","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031295]智慧农业概论[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031297","flagType":"kch","icon":"","iconOpen":"","id":"109","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031297]生物技术与农业[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031108","flagType":"kch","icon":"","iconOpen":"","id":"110","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031108]生命伦理学导论[1.5学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031290","flagType":"kch","icon":"","iconOpen":"","id":"111","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031290]农业与人文[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031302","flagType":"kch","icon":"","iconOpen":"","id":"112","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031302]大学语文[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031301","flagType":"kch","icon":"","iconOpen":"","id":"113","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031301]理解当代中国（英语）[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031058","flagType":"kch","icon":"","iconOpen":"","id":"114","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031058]世界生命科学未解之谜[1学分]","opened":"","pId":"8","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202408181128227","flagType":"002","icon":"","iconOpen":"","id":"9","level":"","name":"<i class='ace-icon fa fa-check-square-o green' style='font-size: 17px;'><\/i> &nbsp;认知与提升(最低修读学分:0,通过学分:1.0,已修课程门数:1,已及格课程门数:1,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"5","sfwc":"是","target":"ifra","title":"","url":"","yxxf":"1.0","zsxf":"0"},{"flagId":"903020101","flagType":"kch","icon":"","iconOpen":"","id":"115","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903020101]信息检索与利用[2学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903060101","flagType":"kch","icon":"","iconOpen":"","id":"116","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903060101]健康教育学[1学分](选修课,85.0(20250101))","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031158","flagType":"kch","icon":"","iconOpen":"","id":"117","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031158]大学生职业生涯规划[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031222","flagType":"kch","icon":"","iconOpen":"","id":"118","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031222]创造性思维与创新方法[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031246","flagType":"kch","icon":"","iconOpen":"","id":"119","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031246]大学生职业规划与指导[1.5学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031260","flagType":"kch","icon":"","iconOpen":"","id":"120","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031260]情绪管理[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031266","flagType":"kch","icon":"","iconOpen":"","id":"121","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031266]实用新闻写作[1.5学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902010108","flagType":"kch","icon":"","iconOpen":"","id":"122","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902010108]托福基础[4学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902010115","flagType":"kch","icon":"","iconOpen":"","id":"123","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902010115]大学拓展英语[3学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902010116","flagType":"kch","icon":"","iconOpen":"","id":"124","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902010116]大学中级英语[3学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902010112","flagType":"kch","icon":"","iconOpen":"","id":"125","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902010112]大学高级英语[3学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902010114","flagType":"kch","icon":"","iconOpen":"","id":"126","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902010114]英语公共演讲[2学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031232","flagType":"kch","icon":"","iconOpen":"","id":"127","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031232]实用大学英语口语[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031271","flagType":"kch","icon":"","iconOpen":"","id":"128","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031271]法语零起点[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031277","flagType":"kch","icon":"","iconOpen":"","id":"129","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031277]俄语零基础[1.5学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031283","flagType":"kch","icon":"","iconOpen":"","id":"130","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031283]英语科技论文阅读与写作[1.5学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031143","flagType":"kch","icon":"","iconOpen":"","id":"131","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031143]职场行为与美学[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031270","flagType":"kch","icon":"","iconOpen":"","id":"132","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031270]心理体验与训练[1.5学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902020401","flagType":"kch","icon":"","iconOpen":"","id":"133","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902020401]应用写作[1.5学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031288","flagType":"kch","icon":"","iconOpen":"","id":"134","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031288]劳动教育理论[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902010107","flagType":"kch","icon":"","iconOpen":"","id":"135","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902010107]雅思基础[4学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902010109","flagType":"kch","icon":"","iconOpen":"","id":"136","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902010109]GRE基础[4学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"902010113","flagType":"kch","icon":"","iconOpen":"","id":"137","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[902010113]商务英语[2学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031231","flagType":"kch","icon":"","iconOpen":"","id":"138","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031231]实用英语写作[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031250","flagType":"kch","icon":"","iconOpen":"","id":"139","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031250]农林英语视听说[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031248","flagType":"kch","icon":"","iconOpen":"","id":"140","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031248]爱情心理学[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031310","flagType":"kch","icon":"","iconOpen":"","id":"141","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031310]学术规范与学术伦理[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031275","flagType":"kch","icon":"","iconOpen":"","id":"142","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031275]绘画分析与心理疗愈[1.5学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031005","flagType":"kch","icon":"","iconOpen":"","id":"143","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031005]大学生KAB创业基础[1学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031041","flagType":"kch","icon":"","iconOpen":"","id":"144","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031041]创造学[1.5学分]","opened":"","pId":"9","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202408181128228","flagType":"002","icon":"","iconOpen":"","id":"10","level":"","name":"<i class='ace-icon fa fa-check-square-o green' style='font-size: 17px;'><\/i> &nbsp;自然与科技(最低修读学分:0,通过学分:0.0,已修课程门数:0,已及格课程门数:0,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"5","sfwc":"是","target":"ifra","title":"","url":"","yxxf":"0.0","zsxf":"0"},{"flagId":"903031280","flagType":"kch","icon":"","iconOpen":"","id":"145","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031280]Python程序设计（Ⅰ）[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031150","flagType":"kch","icon":"","iconOpen":"","id":"146","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031150]数学规划与lingo软件[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031273","flagType":"kch","icon":"","iconOpen":"","id":"147","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031273]数学模型的统计建模[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031211","flagType":"kch","icon":"","iconOpen":"","id":"148","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031211]实用多媒体技术[1学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031252","flagType":"kch","icon":"","iconOpen":"","id":"149","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031252]水土保持与生态环境[1学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031249","flagType":"kch","icon":"","iconOpen":"","id":"150","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031249]网络安全实用技术[1学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031225","flagType":"kch","icon":"","iconOpen":"","id":"151","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031225]园艺植物生理病害[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031261","flagType":"kch","icon":"","iconOpen":"","id":"152","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031261]食用菌栽培学[1学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031210","flagType":"kch","icon":"","iconOpen":"","id":"153","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031210]生活方式与健康学[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901130623","flagType":"kch","icon":"","iconOpen":"","id":"154","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901130623]大学信息技术基础[2.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031170","flagType":"kch","icon":"","iconOpen":"","id":"155","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031170]数学建模[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031279","flagType":"kch","icon":"","iconOpen":"","id":"156","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031279]食品营养与健康[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031253","flagType":"kch","icon":"","iconOpen":"","id":"157","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031253]数学与美[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031240","flagType":"kch","icon":"","iconOpen":"","id":"158","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031240]网络技术与应用技巧[1学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901131502","flagType":"kch","icon":"","iconOpen":"","id":"159","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901131502]MS office高级应用[2学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031282","flagType":"kch","icon":"","iconOpen":"","id":"160","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031282]基础昆虫学[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031126","flagType":"kch","icon":"","iconOpen":"","id":"161","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031126]无土栽培技术[1学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031035","flagType":"kch","icon":"","iconOpen":"","id":"162","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031035]中国昆虫文化赏析[1学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031045","flagType":"kch","icon":"","iconOpen":"","id":"163","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031045]改变世界的动植物[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031036","flagType":"kch","icon":"","iconOpen":"","id":"164","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031036]资源昆虫学[1.5学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031068","flagType":"kch","icon":"","iconOpen":"","id":"165","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031068]植物界的奥妙[1学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903031020","flagType":"kch","icon":"","iconOpen":"","id":"166","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903031020]食品感官鉴评[1学分]","opened":"","pId":"10","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202408041326217","flagType":"005","icon":"","iconOpen":"","id":"11","level":"","name":"<i class='ace-icon fa fa-check-square-o green' style='font-size: 17px;'><\/i> &nbsp;校内任选课(最低修读学分:0,通过学分:42.0,已修课程门数:20,已及格课程门数:20,未及格课程门数:0,必修课未修读:7)","opened":"","pId":"3","sfwc":"是","target":"ifra","title":"","url":"","yxxf":"42.0","zsxf":"0"},{"flagId":"202403111523779","flagType":"001","icon":"","iconOpen":"","id":"12","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;专业基础课(最低修读学分:24,通过学分:18.0,已修课程门数:8,已及格课程门数:8,未及格课程门数:0,必修课未修读:1)","opened":"","pId":"-1","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"18.0","zsxf":"24"},{"flagId":"202403111523786","flagType":"002","icon":"","iconOpen":"","id":"13","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;专业基础必修课(最低修读学分:16,通过学分:14.0,已修课程门数:5,已及格课程门数:5,未及格课程门数:0,必修课未修读:1)","opened":"","pId":"12","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"14.0","zsxf":"16"},{"flagId":"901040351","flagType":"kch","icon":"","iconOpen":"","id":"167","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901040351]地理信息科学[3学分,2024-2025学年秋](必修课,81.0(20250101))","opened":"","pId":"13","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041709","flagType":"kch","icon":"","iconOpen":"","id":"168","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901041709]土壤地理学（Ⅱ）[3学分,2025-2026学年春](必修课,75.0(20260701))","opened":"","pId":"13","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040318","flagType":"kch","icon":"","iconOpen":"","id":"169","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901040318]土地经济学[3学分,2025-2026学年秋](必修课,78.0(20260101))","opened":"","pId":"13","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040329","flagType":"kch","icon":"","iconOpen":"","id":"170","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901040329]土地资源学[3学分,2025-2026学年秋](必修课,84.0(20260101))","opened":"","pId":"13","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040433","flagType":"kch","icon":"","iconOpen":"","id":"171","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901040433]地质学基础（Ⅱ）[2学分,2025-2026学年秋](必修课,80.0(20260101))","opened":"","pId":"13","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040322","flagType":"kch","icon":"","iconOpen":"","id":"172","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040322]土地行政学[2学分,2026-2027学年春]","opened":"","pId":"13","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202403111523785","flagType":"002","icon":"","iconOpen":"","id":"14","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;专业基础限修课(最低修读学分:8,通过学分:4.0,已修课程门数:3,已及格课程门数:3,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"12","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"4.0","zsxf":"8"},{"flagId":"901041602","flagType":"kch","icon":"","iconOpen":"","id":"173","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901041602]GIS空间数据采集与处理[1学分,2024-2025学年春](限修课,86.0(20250701))","opened":"","pId":"14","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041605","flagType":"kch","icon":"","iconOpen":"","id":"174","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901041605]专业英语（土管）[2学分,2025-2026学年秋](限修课,95.0(20260101))","opened":"","pId":"14","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041603","flagType":"kch","icon":"","iconOpen":"","id":"175","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901041603]GIS空间数据分析与应用[1学分,2025-2026学年秋](限修课,63.0(20260101))","opened":"","pId":"14","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040338","flagType":"kch","icon":"","iconOpen":"","id":"176","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040338]土地资源管理专题[2学分,2026-2027学年春]","opened":"","pId":"14","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041606","flagType":"kch","icon":"","iconOpen":"","id":"177","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901041606]土地信息管理[2学分,2026-2027学年秋]","opened":"","pId":"14","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040356","flagType":"kch","icon":"","iconOpen":"","id":"178","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040356]景观生态学[2学分,2026-2027学年秋]","opened":"","pId":"14","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202403111523778","flagType":"001","icon":"","iconOpen":"","id":"15","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;专业课(最低修读学分:21,通过学分:7.0,已修课程门数:3,已及格课程门数:3,未及格课程门数:0,必修课未修读:3)","opened":"","pId":"-1","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"7.0","zsxf":"21"},{"flagId":"202403111523781","flagType":"002","icon":"","iconOpen":"","id":"16","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;专业必修课(最低修读学分:13,通过学分:6.0,已修课程门数:2,已及格课程门数:2,未及格课程门数:0,必修课未修读:3)","opened":"","pId":"15","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"6.0","zsxf":"13"},{"flagId":"901040368","flagType":"kch","icon":"","iconOpen":"","id":"179","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901040368]土地整治学[3学分,2025-2026学年春](必修课,85.0(20260701))","opened":"","pId":"16","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041601","flagType":"kch","icon":"","iconOpen":"","id":"180","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901041601]地籍管理[2学分,2026-2027学年春]","opened":"","pId":"16","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040354","flagType":"kch","icon":"","iconOpen":"","id":"181","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040354]土地资源调查与评价[2学分,2026-2027学年春]","opened":"","pId":"16","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040302","flagType":"kch","icon":"","iconOpen":"","id":"182","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[901040302]不动产估价[3学分,2026-2027学年秋](必修课,92.0(20270101))","opened":"","pId":"16","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040319","flagType":"kch","icon":"","iconOpen":"","id":"183","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040319]土地利用规划学[3学分,2027-2028学年秋]","opened":"","pId":"16","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202403111523783","flagType":"002","icon":"","iconOpen":"","id":"17","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;专业限修课(最低修读学分:8,通过学分:0.0,已修课程门数:0,已及格课程门数:0,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"15","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"0.0","zsxf":"8"},{"flagId":"901041604","flagType":"kch","icon":"","iconOpen":"","id":"184","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901041604]地球表层系统概论[2学分,2026-2027学年秋]","opened":"","pId":"17","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040377","flagType":"kch","icon":"","iconOpen":"","id":"185","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040377]国土空间规划[2学分,2026-2027学年秋]","opened":"","pId":"17","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041607","flagType":"kch","icon":"","iconOpen":"","id":"186","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901041607]土地保护学[2学分,2027-2028学年秋]","opened":"","pId":"17","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040360","flagType":"kch","icon":"","iconOpen":"","id":"187","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040360]房地产经营与管理[2学分,2027-2028学年秋]","opened":"","pId":"17","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202403111523782","flagType":"002","icon":"","iconOpen":"","id":"18","level":"","name":"<i class='ace-icon fa fa-check-square-o green' style='font-size: 17px;'><\/i> &nbsp;专业选修课(最低修读学分:0,通过学分:1.0,已修课程门数:1,已及格课程门数:1,未及格课程门数:0,必修课未修读:0)","opened":"","pId":"15","sfwc":"是","target":"ifra","title":"","url":"","yxxf":"1.0","zsxf":"0"},{"flagId":"903030012","flagType":"kch","icon":"","iconOpen":"","id":"188","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903030012]专业教育与社会需求（土管）[1学分,2024-2025学年秋](选修课,86.0(20250101))","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041704","flagType":"kch","icon":"","iconOpen":"","id":"189","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901041704]土地整治工程管理[2学分,2025-2026学年春]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040358","flagType":"kch","icon":"","iconOpen":"","id":"190","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040358]城乡规划[2学分,2026-2027学年春]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041705","flagType":"kch","icon":"","iconOpen":"","id":"191","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901041705]土地整治工程专题[2学分,2026-2027学年春]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040183","flagType":"kch","icon":"","iconOpen":"","id":"192","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040183]环境影响评价[2.5学分,2026-2027学年春]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041701","flagType":"kch","icon":"","iconOpen":"","id":"193","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901041701]国土空间生态修复[2学分,2026-2027学年秋]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040361","flagType":"kch","icon":"","iconOpen":"","id":"194","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040361]农田水利学概论[2学分,2026-2027学年秋]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040370","flagType":"kch","icon":"","iconOpen":"","id":"195","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040370]土地复垦学[3学分,2026-2027学年秋]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040341","flagType":"kch","icon":"","iconOpen":"","id":"196","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040341]土地政策学[2学分,2026-2027学年秋]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040308","flagType":"kch","icon":"","iconOpen":"","id":"197","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040308]房地产经济学[2学分,2027-2028学年秋]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901040311","flagType":"kch","icon":"","iconOpen":"","id":"198","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901040311]房地产投资分析[2学分,2027-2028学年秋]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041108","flagType":"kch","icon":"","iconOpen":"","id":"199","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901041108]土壤侵蚀与水土保持[2学分,2027-2028学年秋]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"901041107","flagType":"kch","icon":"","iconOpen":"","id":"200","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[901041107]土壤资源调查与评价[2学分,2027-2028学年秋]","opened":"","pId":"18","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202403111523776","flagType":"001","icon":"","iconOpen":"","id":"19","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;实践教学环节(最低修读学分:31,通过学分:6.0,已修课程门数:8,已及格课程门数:8,未及格课程门数:0,必修课未修读:10)","opened":"","pId":"-1","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"6.0","zsxf":"31"},{"flagId":"202403111523780","flagType":"002","icon":"","iconOpen":"","id":"20","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;实践教学必修课(最低修读学分:31,通过学分:6.0,已修课程门数:8,已及格课程门数:8,未及格课程门数:0,必修课未修读:10)","opened":"","pId":"19","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"6.0","zsxf":"31"},{"flagId":"903050102","flagType":"kch","icon":"","iconOpen":"","id":"201","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903050102]社会实践Ⅱ[0.3学分,2024-2025学年春](必修课,98.0(20250701))","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903032002","flagType":"kch","icon":"","iconOpen":"","id":"202","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903032002]劳动[0学分,2024-2025学年秋]","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903050101","flagType":"kch","icon":"","iconOpen":"","id":"203","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903050101]社会实践Ⅰ[0.3学分,2024-2025学年秋](必修课,88.0(20250101))","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"913040202","flagType":"kch","icon":"","iconOpen":"","id":"204","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[913040202]入学教育及军训[1学分,2024-2025学年秋](必修课,85.0(20250101))","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903040202","flagType":"kch","icon":"","iconOpen":"","id":"205","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903040202]国家安全教育[1学分,2024-2025学年秋](必修课,83.0(20250101))","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903050104","flagType":"kch","icon":"","iconOpen":"","id":"206","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903050104]社会实践Ⅳ[0.2学分,2025-2026学年春](必修课,93.0(20260701))","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"911112001","flagType":"kch","icon":"","iconOpen":"","id":"207","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[911112001]测量学教学实习[2学分,2025-2026学年春](必修课,84.0(20260701))","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903050103","flagType":"kch","icon":"","iconOpen":"","id":"208","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[903050103]社会实践Ⅲ[0.2学分,2025-2026学年秋](必修课,95.0(20260101))","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"911040125","flagType":"kch","icon":"","iconOpen":"","id":"209","level":"","name":"<i class='ace-icon fa fa-smile-o fa-1x green' style='font-size: 17px;'><\/i> &nbsp;[911040125]地质学基础课程实习（土管）[1学分,2025-2026学年秋](必修课,95.0(20260101))","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"911041603","flagType":"kch","icon":"","iconOpen":"","id":"210","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[911041603]土地利用调查与评价教学实习[2学分,2026-2027学年春]","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"911040309","flagType":"kch","icon":"","iconOpen":"","id":"211","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[911040309]土地信息技术综合实习[2学分,2026-2027学年春]","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"911041604","flagType":"kch","icon":"","iconOpen":"","id":"212","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[911041604]土地资源类课程综合实习[2学分,2026-2027学年秋]","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"911040303","flagType":"kch","icon":"","iconOpen":"","id":"213","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[911040303]不动产估价教学实习[1学分,2026-2027学年秋]","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"903032001","flagType":"kch","icon":"","iconOpen":"","id":"214","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[903032001]毕业教育[0学分,2027-2028学年春]","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"911041601","flagType":"kch","icon":"","iconOpen":"","id":"215","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[911041601]毕业论文（土管）[8学分,2027-2028学年春]","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"911041602","flagType":"kch","icon":"","iconOpen":"","id":"216","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[911041602]毕业实习（土管）[8学分,2027-2028学年春]","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"911040313","flagType":"kch","icon":"","iconOpen":"","id":"217","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[911040313]课题设计实习（土管）[1学分,2027-2028学年秋]","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"911040308","flagType":"kch","icon":"","iconOpen":"","id":"218","level":"","name":"<i class='ace-icon fa fa-meh-o fa-1x light-grey' style='font-size: 17px;'><\/i> &nbsp;[911040308]土地利用规划教学实习[1学分,2027-2028学年秋]","opened":"","pId":"20","sfwc":"","target":"ifra","title":"","url":"#","yxxf":"","zsxf":""},{"flagId":"202403111523790","flagType":"002","icon":"","iconOpen":"","id":"21","level":"","name":"<i class='ace-icon fa fa-kz blue' style='font-size: 17px;'><\/i> &nbsp;选修课(最低修读学分:11.5,通过学分:5.5)","opened":"","pId":"-1","sfwc":"否","target":"ifra","title":"","url":"","yxxf":"0.0","zsxf":"11.5"}];

		$(document).ready(function () {

			$.fn.zTree.init($("#treeDemo"), setting, zNodes);

			expandKzByRule("treeDemo");

			$("#expandAllBtn").bind("click", {type: "expandAll"}, expandNode);

			$("#collapseAllBtn").bind("click", {type: "collapseAll"}, expandNode);

		});



		function expandKzByRule(ztreeId) {

			var treeObj = $.fn.zTree.getZTreeObj(ztreeId);

			if (!treeObj) return;



			var nodes = treeObj.transformToArray(treeObj.getNodes());

			treeObj.expandAll(false);



			for (var i = 0; i < nodes.length; i++) {

				var node = nodes[i];

				if (node.flagType == "001") {

					treeObj.expandNode(node, true, false, false);

				}

			}

		}





		function expandNode(e) {

			var zTree = $.fn.zTree.getZTreeObj("treeDemo"),

					type = e.data.type,

					nodes = zTree.getSelectedNodes();

			if (type == "expandAll") {

				zTree.expandAll(true);

			} else if (type == "collapseAll") {

				zTree.expandAll(false);

			}

		}



		function showKz(kzArray) {



			var kzArray2 = (kzArray.substring(0, kzArray.length - 1)).split(",");

			var wckz = 0;

			var wwckz = 0;

			for (var i = 0; i < kzArray2.length; i++) {

				if (kzArray2[i] >= 100) {

					wckz++;

				} else {

					wwckz++;

				}

			}

			var temp = Math.min.apply(null, kzArray2);

			temp = temp.toFixed(2) + "%";

			$("#wckz").html(wckz);

			$("#wwckz").html(wwckz);

			$("#zdwckzjd").html(temp);

		}



		jQuery(function ($) {

			var oldie = /msie\s*(8|7|6)/.test(navigator.userAgent.toLowerCase());

			$('.easy-pie-chart.percentage').each(function () {

				$(this).easyPieChart({

					barColor: $(this).data('color'),

					trackColor: '#EEEEEE',

					scaleColor: false,

					lineCap: 'butt',

					lineWidth: 4,

					animate: oldie ? false : 75,

					size: 46

				}).css('color', $(this).data('color'));

			});

		});

		$(function () {

			$('div').scrollspy({target: '.navbar-example'});

		});



		function returnPgae() {

			window.location.href = "/student/integratedQuery/planCompletion/index";



		}

	

        try {
            ace.settings.check('navbar', 'fixed')
        } catch (e) {
        }
    

        try {
            ace.settings.check('main-container', 'fixed')
        } catch (e) {
        }
    

            try {
                ace.settings.check('sidebar', 'fixed')
            } catch (e) {
            }
        

            try {
                ace.settings.check('sidebar', 'collapsed')
            } catch (e) {
            }
        

                try {
                    ace.settings.check('breadcrumbs', 'fixed')
                } catch (e) {
                }
            


							var $assets = "assets";//this will be used in fuelux.tree-sampledata.js

						





		var option;

		jQuery(function ($) {

			if ("0" == 1) {

				option = {

					title: {

						text: '毕业要求达成度',

						//					left: 'center',

						top: 'top',

					},

					tooltip: {},

					legend: {

						data: ['2024级土地资源管理培养方案'],

						type: 'scroll',

						//					orient: 'vertical',

						//					x: 'left',

						//					top: 'middle'

					},

					radar: {

						splitNumber: 5,//雷达图圈数

						radius: 90,

						name: {

							textStyle: {

								color: '#fff',

								backgroundColor: '#999',

								borderRadius: 3,

								padding: [3, 5]

							}

						},

						/*axisLabel: {

						 show: true,

						 fontSize: 12,

						 color: '#838D9E',

						 showMaxLabel: false, //不显示最大值，即外圈不显示数字30

						 showMinLabel: false //显示最小数字，即中心点显示0

						 },*/

						indicator: []

					},

					series: [{

						name: '毕业要求达成度',

						type: 'radar',

						// areaStyle: {normal: {}},

						data: [

							{

								value: [],

								name: '2024级土地资源管理培养方案',

								label: {

									show: true,

									formatter: function (params) {

										return params.value;

									}

								}

							}

						]

					}]

				};

				//初始化echarts实例

				var myChart = echarts.init(document.getElementById('echart_wcd'), 'vintage');

				myChart.setOption(option);

				//初始化echarts实例

				/*var myChart1 = echarts.init(document.getElementById('echart_wcd'), 'vintage');

				 myChart1.setOption(option);*/

			}

		});



		



	

	$(function() {
		let isMobile = urp.isMobile();
		if(isMobile) {
			$("#navbar,#breadcrumbs,#sidebar").addClass("hide");;
		}else{
			$("#navbar,#breadcrumbs,#sidebar").removeClass("hide");;
		}
		
		
	    var bar = $.cookie('selectionBar');
	    if (bar && bar != 0) {
	        if (true) {
	            var barObj = document.getElementById(bar);
	            var pts = $(barObj).parents("li");
	            for (var i = pts.length - 1; i >= 0; i--) {
	               	if (!$(pts[i]).hasClass("open")) {
	               		$(pts[i]).addClass("open");
	                	$(pts[i]).children("ul").addClass("nav-show").attr("style", "display: block;");
	                }
	            }
	            barObj == null ? barObj = document.getElementById(bar) : barObj.className = "active";
	            $(barObj).find("a").prepend("<i class='menu-icon fa fa-caret-right'></i>");
	        }
	
	        var lastmenu = $("#" + bar).find("a").first().text();
	        var secmenu = $("#" + bar).parent().parent().find("a").first().text();
	        var firmenu = $("#" + bar).parent().parent().parent().parent().find("a").first().text();
	
	        $("#lastmenu").html(lastmenu.replace(/(^\s*)|(\s*$)/g, ""));
	        $("#lastmenu").attr("menuid", bar);
	        $("#secmenu").html(secmenu.replace(/(^\s*)|(\s*$)/g, ""));
	        $("#secmenu").attr("menuid", $("#" + bar).parent().parent().attr("id"));
	        $("#firmenu").html(firmenu.replace(/(^\s*)|(\s*$)/g, ""));
	        $("#firmenu").attr("menuid", $("#" + bar).parent().parent().parent().parent().attr("id"));
	    } else {
	        $("#lastmenu").remove();
	        $("#secmenu").remove();
	        $("#firmenu").remove();
	    }
	});


        function openMenuRecommend() {
            layer.open({
                type: 2,
                title: '智能应用推荐',
                shadeClose: true,
                shade: 0.6,
                area: ['600px', '520px'],
                content: '/student/menu-recommend/page'
            });
        }
    