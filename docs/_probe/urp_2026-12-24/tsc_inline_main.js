



		var nosjddData = [];



		$(function () {

			searchSemester();

			queryXxapinfo();

			queryExperiment();

			

			if ("100024" == "100036") {

				queryPracticalTraining();

			}

			

		});





		function searchSemester() {

			url = "/student/courseSelect/thisSemesterCurriculum/ajaxStudentSchedule/callback";

			$.get(url, function (courseInfo) {

				var infoArr = JSON.parse(JSON.stringify(courseInfo));

				var hasTime = infoArr["xkxx"];

				var dateList = infoArr["dateList"];

				var allUnits = infoArr["allUnits"];



				coursetable.init("mycoursetable", "", "");

				$("#temp_title").remove();

				$("#temp_subtitle").remove();

				fillCourseTable(hasTime, infoArr["csz"], infoArr["rwbgLists"]);

				fillInfoList(dateList, allUnits, infoArr["csz"]);

				divBuild();

			});

		}



		function fillInfoList(dateList, allUnits, csz) {

			var tcont = "";

			if (dateList.length > 0) {

				tcont = "<div class='tab-content'><ul class='nav nav-tabs' id='myTab'>";

				tcont += "";

				for (var i = 0; i < dateList.length; i++) {

					var date = dateList[i];

					tcont += "<li";

					if (i == 0) {

						tcont += " class='active'";

					}

					tcont += ">";

					if (date.programPlanCode == null) {

						tcont += "<a href='#tab' data-toggle='tab'>没有培养计划的课程&nbsp;&nbsp;总学分：" + date.totalUnits + "</a>";

					} else {

						tcont += "<a href='#tab" + date.programPlanCode + "' data-toggle='tab'>" + date.programPlanName + "&nbsp;&nbsp;总学分：" + date.totalUnits + "</a>";

					}

					tcont += "</li>";

				}

				tcont += "</ul>";





				for (var i = 0; i < dateList.length; i++) {

					var date = dateList[i];

					var id = "tab" + date.programPlanCode;



					if (date.programPlanCode == null) {

						id = "tab";

					}

					tcont += "<div class='tab-pane fade ";

					if (i == 0) {

						tcont += " in active";

					}

					tcont += "' id='" + id + "'>";

					tcont += "<table class='table table-striped table-bordered'>";



					tcont += "<thead><tr>";

					tcont += "<th style='font-weight: bold;'>课程号</th><th style='font-weight: bold;'>课程名</th>";

					if ("100010" != "100036") {

						tcont += "<th style='font-weight: bold;'>教学日历</th>";

					}

					tcont += "<th style='font-weight: bold;'>教学大纲</th><th style='font-weight: bold;'>课序号</th>";

					tcont += "<th style='font-weight: bold;'>学分</th><th style='font-weight: bold;'>课程属性</th><th style='font-weight: bold;'>课程类别</th><th style='font-weight: bold;'>考试类型</th>";

					if("100036" == "100048"){

						tcont += "<th style='font-weight: bold;'>考核大纲</th>";

					}

					tcont += "<th style='font-weight: bold;'>教师</th>";

					tcont += "<th style='font-weight: bold;'>修读方式</th><th style='font-weight: bold;'>选课状态</th>";

					if ("100027" != "100036") {

						tcont += "<th style='font-weight: bold;'>排课备注</th>";

					}

					if ("100006" == "100036") {

						tcont += "<th style='font-weight: bold;'>选课限制说明</th>";

					}

					tcont += "<th style='font-weight: bold;'>QQ/微信群</th>";

					if (csz == "1") {

						tcont += "<th style='font-weight: bold;'>时间</th>";

						tcont += "<th style='font-weight: bold;'>地点</th></tr>";

					}

					tcont += "</thead><tbody>";

					if (date.selectCourseList != null) {

						for (var j = 0; j < date.selectCourseList.length; j++) {

							var selectCourse = date.selectCourseList[j];

							var classInfo = "";

							var size = 0, skzcnum = 0, sksjnum = 0;

							;

							if (csz == "1") {

								if (selectCourse.timeAndPlaceList != null && selectCourse.timeAndPlaceList.length > 0) {

									for (var k = 0; k < selectCourse.timeAndPlaceList.length; k++) {

										var timeAndPlace = selectCourse.timeAndPlaceList[k];

										if (selectCourse.id.coureNumber == timeAndPlace.coureNumber && selectCourse.id.coureSequenceNumber == timeAndPlace.coureSequenceNumber) {

											if (size != 0) {

												classInfo += "<tr>";

											}

											size++;

											classInfo += "<td>" + (timeAndPlace.weekDescription == null ? "" : timeAndPlace.weekDescription) + " / ";

											classInfo += "星期" + (timeAndPlace.classDay == null ? "" : urp.translationWeek(timeAndPlace.classDay)) + " / ";

											classInfo += (timeAndPlace.classSessions == null ? "" : urp.mergeSession(timeAndPlace.classSessions, timeAndPlace.continuingSession)) + "</td>";

											classInfo += "<td>" + (timeAndPlace.campusName == null ? "" : timeAndPlace.campusName) + " / ";

											classInfo += (timeAndPlace.teachingBuildingName == null ? "" : timeAndPlace.teachingBuildingName) + " / ";

											classInfo += (timeAndPlace.classroomName == null ? "" : timeAndPlace.classroomName) + "</td></tr>";

											if (timeAndPlace.classDay == "" || timeAndPlace.classDay == null) {

												sksjnum++;

											}

										}

									}

								} else if (selectCourse.skzcs != null && selectCourse.skzcs != "") {

									skzcnum++;

									sksjnum++;

									classInfo += "<td>" + (selectCourse.skzcs == null ? "" : selectCourse.skzcs) + "</td>";

								}

							}

							if (size == 0) {

								if (csz == "1") {

									if (skzcnum == 0) {

										classInfo += "<td></td>";

									}



									classInfo += "<td></td></tr>";

								}

								size = 1;



								//存放未分配时间地点的选课信息

								var tempjson = {};

								tempjson.kch = selectCourse.id.coureNumber == null ? "" : selectCourse.id.coureNumber;

								tempjson.kcm = selectCourse.courseName == null ? "" : selectCourse.courseName;

								tempjson.kxh = (selectCourse.id.coureSequenceNumber == null ? "" : selectCourse.id.coureSequenceNumber) + (selectCourse.zkxh == null ? "" : ("（主课序号：" + selectCourse.zkxh + "）"));

								tempjson.xf = selectCourse.unit == null ? "" : selectCourse.unit;

								tempjson.kcsx = selectCourse.coursePropertiesName == null ? "" : selectCourse.coursePropertiesName;

								tempjson.kclb = selectCourse.courseCategoryName == null ? "" : selectCourse.courseCategoryName;

								tempjson.kslx = selectCourse.examTypeName == null ? "" : selectCourse.examTypeName;

								tempjson.js = selectCourse.attendClassTeacher == null ? "" : selectCourse.attendClassTeacher;

								tempjson.xdfs = selectCourse.studyModeName == null ? "" : selectCourse.studyModeName;

								tempjson.xkzt = selectCourse.selectCourseStatusName == null ? "" : selectCourse.selectCourseStatusName;

								tempjson.pkbz = selectCourse.pkbz == null ? "" : selectCourse.pkbz;

								if ("100006" != "100036") {

									tempjson.xkxz = selectCourse.restrictedCondition == null ? "" : selectCourse.restrictedCondition;

								}

								nosjddData.push(tempjson);

							}

							tcont += "<tr>";

							tcont += "<td rowspan='" + size + "'>" + (selectCourse.id.coureNumber == null ? "" : selectCourse.id.coureNumber) + "</td>";

							if (sksjnum > 0) {

								tcont += "<td rowspan='" + size + "' style='background-color:#ef798d!important;'><font style='color:white;'>" + (selectCourse.courseName == null ? "" : selectCourse.courseName) + "</font></td>";

							} else {

								tcont += "<td rowspan='" + size + "'>" + (selectCourse.courseName == null ? "" : selectCourse.courseName) + "</td>";

							}

							if ("100010" != "100036") {

								tcont += "<td rowspan='" + size + "'><div class='btn-group'>";

								tcont += "<button data-toggle='dropdown' class='btn btn-xs btn-primary btn-white dropdown-toggle'>日历";

								tcont += "<i class='ace-icon fa fa-angle-down icon-on-right'></i>";

								tcont += "</button>";

								tcont += "<ul class='dropdown-menu'>";



								var js = selectCourse.rlFlag.split("|");

								for (var m = 0; m < js.length; m++) {

									if (js[m] != "") {

										var jss = js[m].split(",");

										tcont += "<li><a href='javascript:void(0);' title='" + jss[1] + "' onclick='toClick(\"" + selectCourse.id.executiveEducationPlanNumber + "\", \"" + selectCourse.id.coureNumber + "\", \"" + selectCourse.id.coureSequenceNumber + "\", \"" + jss[0] + "\", \"rl\", this);'>" + jss[1] + "</a></li>";

									}

								}

								tcont += "</ul></div></td>";



								tcont += "<td rowspan='" + size + "'><div class='btn-group'>";

								tcont += "<button data-toggle='dropdown' class='btn btn-xs btn-primary btn-white dropdown-toggle'>大纲<i class='ace-icon fa fa-angle-down icon-on-right'></i></button>";

								tcont += "<ul class='dropdown-menu'>";



								

								var js = selectCourse.dgFlag.split("|");

								var ywjs = selectCourse.ywdgFlag.split("|");

								for (var m = 0; m < js.length; m++) {

									if (js[m] != "") {

										tcont += "<li><a href='javascript:void(0);' onclick='toClick(\"" + selectCourse.id.executiveEducationPlanNumber + "\", \"" + selectCourse.id.coureNumber +

											"\", \"" + selectCourse.id.coureSequenceNumber + "\", \"\", \"dg\", this);'>中文大纲</a></li>";

										tcont += "<li><a href='javascript:void(0);' onclick='toClick(\"" + selectCourse.id.executiveEducationPlanNumber + "\", \"" + selectCourse.id.coureNumber +

											"\", \"" + selectCourse.id.coureSequenceNumber + "\", \"\", \"ywdg\", this);'>英文大纲</a></li>";

									}

								}

								



								tcont += "</ul></div></td>";

							} else {

								tcont += "<td rowspan='" + size + "'> <button onclick='downloadOutline(\"" + selectCourse.id.coureNumber + "\");'>下载大纲</button></td>";



							}

							tcont += "<td rowspan='" + size + "'>" + (selectCourse.id.coureSequenceNumber == null ? "" : selectCourse.id.coureSequenceNumber) + (selectCourse.zkxh == null ? "" : ("（主课序号：" + selectCourse.zkxh + "）")) + "</td>";

							tcont += "<td rowspan='" + size + "'>" + (selectCourse.unit == null ? "" : selectCourse.unit) + "</td>";

							tcont += "<td rowspan='" + size + "'>" + (selectCourse.coursePropertiesName == null ? "" : selectCourse.coursePropertiesName) + "</td>";

							tcont += "<td rowspan='" + size + "'>" + (selectCourse.courseCategoryName == null ? "" : selectCourse.courseCategoryName) + "</td>";

							tcont += "<td rowspan='" + size + "'>" + (selectCourse.examTypeName == null ? "" : selectCourse.examTypeName) + "</td>";

							if("100036" == "100048"){

								tcont += "<td rowspan='" + size + "'>";

								if(selectCourse.khdg != ""){

									tcont += "<button title='查看' type='button' class='btn btn-xs btn-info btn-round' onclick='openToViewPage(\"" + selectCourse.id.executiveEducationPlanNumber + "\",\"" + selectCourse.id.coureNumber + "\",\"" + selectCourse.id.coureSequenceNumber + "\",\"" + selectCourse.khdg + "\")'>"

											+ "<i class='ace-icon fa fa-eye bigger-120'></i>查看</button>";

								}

								tcont += "</td>";

							}

							tcont += "<td rowspan='" + size + "'>" + (selectCourse.attendClassTeacher == null ? "" : selectCourse.attendClassTeacher) + "</td>";

							tcont += "<td rowspan='" + size + "'>" + (selectCourse.studyModeName == null ? "" : selectCourse.studyModeName) + "</td>";

							tcont += "<td rowspan='" + size + "'>" + (selectCourse.selectCourseStatusName == null ? "" : selectCourse.selectCourseStatusName) + "</td>";

							if ("100027" != "100036") {

								tcont += "<td rowspan='" + size + "'>" + (selectCourse.pkbz == null ? "" : selectCourse.pkbz) + "</td>";

							}

							if ("100006" == "100036") {

								tcont += "<td rowspan='" + size + "'>" + (selectCourse.restrictedCondition == null ? "" : selectCourse.restrictedCondition) + "</td>";

							}

							if (selectCourse.sfyx == "1") {

								tcont += "<td style='cursor:pointer;' rowspan='" + size + "' title='点击即可放大图片'><img src='/student/courseSelect/thisSemesterCurriculum/erwm/" + selectCourse.id.executiveEducationPlanNumber + "/" + selectCourse.id.coureNumber + "/" + selectCourse.id.coureSequenceNumber + "' style='width: 60px; height: 60px;'\

            	     	       onclick='aaa(this);'></td>";

							} else {

								if (selectCourse.qqqh != "") {

									tcont += "<td rowspan='" + size + "'>" + (selectCourse.qqqh == null ? "" : selectCourse.qqqh) + "</td>";

								} else {

									tcont += "<td rowspan='" + size + "'></td>";

								}

							}

							tcont += classInfo;

						}

					}

					tcont += "</tbody></table>";



					tcont += "</div>";

				}

				tcont += "</div>";

				tcont += "<div style='text-align:right'>总学分：" + allUnits + "</div>";

			}

			if (tcont == "") {

				var message = "<div class='alert alert-warning'>暂时未找到相关内容<br></div>";

				$("#infoTable").html(message);

			} else {

				$("#infoTable").html(tcont);

			}



		}



		function aaa(obj) {

			if (check()) {

				$("#forNewTab").attr("href", obj.src);

				$("#forNewTab")[0].click();

			} else {

				layer.open({

					title: '<i class="ace-icon fa fa-exclamation-triangle bigger-130"></i>  操作提示',

					content: '手机访问系统时，如何识别微信群二维码：<br>1、将微信群的二维码保存到手机本地；<br/>2、使用微信--扫一扫--识别相册中的二维码。',

					btn: ['确定'],

					yes: function (index, layero) {

						$("#forNewTab").attr("href", obj.src);

						$("#forNewTab")[0].click();

					},

				});

			}



		}



		function openToViewPage(zxjxjhh, kch, kxh, ksdgid) {

			var modal = urp.addModelHt("90%");

			var url = "/student/courseSelect/thisSemesterCurriculum/openToViewPage?zxjxjhh=" + zxjxjhh + "&kch=" + kch + "&kxh=" + kxh + "&ksdgid=" + ksdgid;

			modal.modal({

				remote: url

			}).on("hidden.bs.modal", function () {

				modal.remove();

			});

		}





		//判断网页是否为手机打开,返回true表示为pc端打开，返回false表示为手机端打开

		function check() {

			var userAgentInfo = navigator.userAgent;

			var Agents = new Array("Android", "iPhone", "SymbianOS", "Windows Phone", "iPad", "iPod");

			var flag = true;

			for (var v = 0; v < Agents.length; v++) {

				if (userAgentInfo.indexOf(Agents[v]) > 0) {

					flag = false;

					break;

				}

			}

			return flag;

		}



		var rwbgList = "";



		function fillCourseTable(hasTime, csz, rwbgLists) {

			rwbgList = rwbgLists;

			$('#course-tbody').html("");

			var size = 0;

			var trHt = "<h4 class='header smaller lighter grey'><i class='fa fa-info-circle'></i> 课程信息</h4>"

				+ "<div class='tab-pane active' id='tab2155'><table class='table table-striped table-bordered'>"

				+ "<thead><tr><td style='font-weight: bold;'>课程号</td><td style='font-weight: bold;'>课程名</td>";

			if ("100010" != "100036") {

				trHt += "<td style='font-weight: bold;'>教学日历</td>";

			}

			trHt += "<td style='font-weight: bold;'>教学大纲</td><td style='font-weight: bold;'>课序号</td>";

			if (csz == "1") {

				trHt += "<td style='font-weight: bold;'>时间</td><td style='font-weight: bold;'>地点</td>";

			}

			trHt += "</tr></thead><tbody>";

			$.map(hasTime[0], function (val, key) {

				var week = "", courseinfo = null, temp;

				for (var i = 0, ten = val.timeAndPlaceList.length; i < ten; i++) {

					var temp_sjdd = val.timeAndPlaceList[i];

					var id = temp_sjdd.classDay + "_" + temp_sjdd.classSessions;

					var teacherInfo = val.rlFlag.split("|");

					if ($("#" + id + " div.class_div").size() < 2) {

						var c_names = colorClass.getDivColorClass(val.id.coureNumber + "_" + val.id.coureSequenceNumber).split(",");

						var endJc = temp_sjdd.classSessions + temp_sjdd.continuingSession - 1;

						var cont = "<div class='class_div box_font div_style " + c_names[0] + " ace-thumbnails1' classNum = '" + temp_sjdd.continuingSession + "'>"

							+ "<p class='" + c_names[1] + "'>" + val.courseName + "_" + val.id.coureSequenceNumber + "</p>"

							+ "<p class='kcb_p_gray'>" + val.attendClassTeacher + "</p>";

						if (csz == "1") {

							cont += "<p class='kcb_p_gray'>" + week + temp_sjdd.weekDescription + "</p>"

								+ "<p class='kcb_p_gray'>" + temp_sjdd.classSessions + "-" + endJc + "节</p>"

								+ "<p class='" + c_names[2] + "'>" + temp_sjdd.campusName + temp_sjdd.teachingBuildingName + temp_sjdd.classroomName + "</p>";

						}

						cont += "<div class='tools'>";

						if ("100010" != "100036") {

							var js = val.rlFlag.split("|");

							for (var m = 0; m < js.length; m++) {

								if (js[m] != "") {

									var jss = js[m].split(",");

									cont += "<a style='cursor:pointer;' title='" + jss[1] + "' onclick='toClickInfo(\"" + val.id.executiveEducationPlanNumber + "\", \"" + val.id.coureNumber

										+ "\", \"" + val.id.coureSequenceNumber + "\",\"" + jss[0] + "\", \"rl\", this);'><i class='ace-icon fa fa-calendar'></i></a>";

								}

							}



							

							var js = val.dgFlag.split("|");

							var ywjs = val.ywdgFlag.split("|");

							for (var m = 0; m < js.length; m++) {

								if (js[m] != "") {

									cont += "<a style='cursor:pointer;' title = '中文大纲' onclick='toClickInfo(\"" + val.id.executiveEducationPlanNumber + "\", \"" + val.id.coureNumber

										+ "\", \"" + val.id.coureSequenceNumber + "\", \"\", \"dg\", this);'><i class='ace-icon fa fa-tasks'></i></a>";

									cont += "<a style='cursor:pointer;' title = '英文大纲' onclick='toClickInfo(\"" + val.id.executiveEducationPlanNumber + "\", \"" + val.id.coureNumber

										+ "\", \"" + val.id.coureSequenceNumber + "\", \"\", \"ywdg\", this);'><i class='ace-icon fa fa-tasks'></i></a>";

								}

							}

							

						} else {

							cont += "<a style='cursor:pointer;' onclick='downloadOutline(\"" + val.id.coureNumber + "\");'><i class='ace-icon fa fa-tasks'></i></a>";

						}

						cont += "</div></div>";

						week = "";



						if ($("#" + id).html() == "") {

							$("#" + id).html(cont);

						} else {

							$("#" + id).append(cont);

						}

					} else {

						trHt += "<tr><td>" + val.id.coureNumber + "</td><td>" + val.courseName + "</td>";

						/* if("100010" != "100036"){ */

						trHt += "<td><div class='btn-group'>\

								<button data-toggle='dropdown' class='btn btn-xs btn-primary btn-white dropdown-toggle'>日历<i class='ace-icon fa fa-angle-down icon-on-right'></i></button>\

								<ul class='dropdown-menu'>";

						var js = val.rlFlag.split("|");

						for (var m = 0; m < js.length; m++) {

							if (js[m] != "") {

								var jss = js[m].split(",");

								trHt += "<li><a href='javascript:void(0);' title='" + jss[1] + "' onclick='toClick(\"" + val.id.executiveEducationPlanNumber + "\", \"" + val.id.coureNumber +

									"\", \"" + val.id.coureSequenceNumber + "\", \"" + jss[0] + "\", \"rl\", this);'>" + jss[1] + "</a></li>";

							}

						}

						trHt += "</ul></div></td>";

						trHt += "<td><div class='btn-group'>\

								<button data-toggle='dropdown' class='btn btn-xs btn-primary btn-white dropdown-toggle'>\

									大纲\

									<i class='ace-icon fa fa-angle-down icon-on-right'></i>\

								</button>\

								<ul class='dropdown-menu'>";

						var js = val.dgFlag.split("|");

						var ywjs = val.ywdgFlag.split("|");

						for (var m = 0; m < js.length; m++) {

							if (js[m] != "") {

								trHt += "<li><a href='javascript:void(0);' onclick='toClick(\"" + val.id.executiveEducationPlanNumber + "\", \"" + val.id.coureNumber +

									"\", \"" + val.id.coureSequenceNumber + "\", \"\", \"dg\", this);'>中文大纲</a></li>";

								trHt += "<li><a href='javascript:void(0);' onclick='toClick(\"" + val.id.executiveEducationPlanNumber + "\", \"" + val.id.coureNumber +

									"\", \"" + val.id.coureSequenceNumber + "\", \"\", \"ywdg\", this);'>英文大纲</a></li>";

							}

						}

						trHt += "</ul></div></td>";

						/* }else{

						 trHt += "<td rowspan='" + size + "'> <button onclick='downloadOutline(\""+val.id.coureNumber+"\");'>下载大纲</button></td>";

						 } */

						trHt += "<td>" + val.id.coureSequenceNumber + "</td>";

						if (csz == "1") {

							trHt += "<td>" + temp_sjdd.weekDescription + ">>星期" + (temp_sjdd.classDay == null ? "" : urp.translationWeek(temp_sjdd.classDay)) + ">>";

							trHt += (temp_sjdd.classSessions == null ? "" : urp.mergeSession(temp_sjdd.classSessions, temp_sjdd.continuingSession)) + "</td>";

							trHt += "<td>" + temp_sjdd.campusName + ">>" + temp_sjdd.teachingBuildingName + ">>" + temp_sjdd.classroomName + "</td>";

						}

						trHt += "</tr>";

						size++;

					}

				}

			});

			if (size > 0) {

				$("#h4_id1").html("<i class='fa fa-calendar'></i> 选课管理（已安排的理论课）<span class='label label-lg label-yellow arrowed-in'>当前有" + size + "门课程未显示，请点<a style='cursor:pointer;' onclick='queryOtherCourse();return false;'>这里</a>查看</span><span class='right_top_oper'><button class='btn btn-info btn-xs btn-round' onclick='dy();'><i class='ace-icon fa fa-print bigger-120'></i>打印课表</button>" +

					"</span>");

				trHt += "</tbody></table></div>";

				$("#other-course").html(trHt);

			}

			var rwbgs = "<h4 class='header smaller lighter grey' id='table-title'><i class='fa fa-info-circle'></i> 授课类型变更后课程信息</h4>"

				+ "<div class='tab-pane active' id='tab2155'>"

				+ "<table class='table table-striped table-bordered'><thead><tr>"

				+ "<td style='font-weight: bold;'>课程号</td><td style='font-weight: bold;'>课程名</td>"

				+ "<td style='font-weight: bold;'>课序号</td><td style='font-weight: bold;'>教师</td><td style='font-weight: bold;'>周次</td>"

				+ "<td style='font-weight: bold;'>星期</td><td style='font-weight: bold;'>节次</td>"

				+ "<td>变更类型</td><td>授课平台</td><td>课堂群号</td><td>课堂二维码</td></tr></thead><tbody>";

			var rwbgs_tab = "";

			if (rwbgLists != null) {

				$.each(rwbgLists, function (i, v) {

					rwbgs_tab += "<tr><td>" + (v[10] == null ? "" : v[10]) + "</td><td>" + (v[12] == null ? "" : v[12]) + "</td>"

						+ "<td>" + (v[11] == null ? "" : v[11]) + "</td><td>" + (v[13] == null ? "" : v[13]) + "</td><td>" + (v[3] == null ? "" : v[3]) + "</td>"

						+ "<td>" + (v[4] == null ? "" : v[4]) + "</td><td>" + (v[5] == null ? "" : v[5]) + "</td>"

						+ "<td>" + (v[6] == null ? "" : v[6]) + "</td><td>" + (v[7] == null ? "" : v[7]) + "</td>"

						+ "<td>" + (v[8] == null ? "" : v[8]) + "</td><td><img onclick='showImg(this)' src='/student/courseSelect/calendarSemesterCurriculum/index/getPhoto/" + v[0] + "' style='height: 100px;'></img></td></tr>";

				});



			}

			if (rwbgs_tab != "") {

				rwbgs = rwbgs + rwbgs_tab + "</tbody></table></div>";

				$('#rwskxxbg-course').html(rwbgs);

				$("#rwskxxbg-course").show();

			}

		}



		function showImg(obj) {

			var src = $(obj).attr("src");

			layer.open({

				type: 1,

				title: false,

				closeBtn: 0,

				area: ['500px'],

				skin: 'layui-layer-nobg', //没有背景色

				shadeClose: true,

				content: '<img src="' + src + '" style="max-width: 100%;">'

			});

		}



		function queryOtherCourse() {

			$("#other-course").show();

		}



		$(window).resize(function () {

			divBuild();

		});



		function divBuild() {

			$("div.class_div").removeAttr("style");

			$("div.class_div").css("position", "absolute");

			var tdWidth = $("#mycoursetable td").css("width");

			$("div.class_div").each(function (i, v) {

				if ($(v).siblings().size() > 0) {

					$(v).css("width", tdWidth.substring(0, tdWidth.length - 2) / 2 + "px");

				} else {

					$(v).css("width", tdWidth);

				}

			});

			var hd = 0;

			$("#courseTableBody tr").each(function (i, v) {

				if ($(v).height() > hd) {

					hd = $(v).height();

				}

			});

			$("div.class_div").each(function (i, v) {

				if ($(v).height() / $(v).attr("classNum") > hd) {

					hd = $(v).height() / $(v).attr("classNum");

				}

			});

			$("#courseTableBody tr").height(hd + "px");

			var tdWidth = $("#mycoursetable td").css("width");

			$("div.class_div").each(function (i, v) {

				$(v).css("height", $("#courseTableBody tr").height() * $(v).attr("classNum") + "px");

				$(v).css("top", $(v).parent("td").offset().top - $('#page-content-template').offset().top - 12);

				if ($(v).siblings().size() > 0) {

					if ($(v).next().size() > 0) {

						$(v).css("left", $(v).parent("td").offset().left - $('#page-content-template').offset().left + "px");

					} else {

						$(v).css("left", $(v).parent("td").offset().left - $('#page-content-template').offset().left + tdWidth.substring(0, tdWidth.length - 2) / 2 + "px");

					}

				} else {

					$(v).css("left", $(v).parent("td").offset().left - $('#page-content-template').offset().left + "px");

				}

			});

		}



		function toClick1(zxjxjhh, kch, kxh) {

			window.location.href = "/student/courseSelect/thisSemesterCurriculum/" + zxjxjhh + "/" + kch + "/" + kxh;

		}



		function toClick(zxjxjhh, kch, kxh, jsh, lx, obj) {

			var index;

			if (lx == "rl") {//日历

				

				$.ajax({

					url: "/student/courseSelect/calendarSemesterCurriculum/indexcheckCanlendar",

					method: "post",

					data: "zxjxjhh=" + zxjxjhh + "&kch=" + kch + "&kxh=" + kxh,

					dataType: "json",

					beforeSend: function () {

						index = layer.load(0, {

							shade: [0.2, "#000"] //0.1透明度的白色背景

						});

					},

					complete: function () {

						layer.close(index);

					},

					success: function (data) {

						if (data.data == "0") {

							var modal = urp.addModelHt("90%");

							var url = "/student/courseSelect/calendarSemesterCurriculum/canlendar_show?zxjxjhh=" + zxjxjhh + "&kch=" + kch + "&kxh=" + kxh + "&jsh=" + jsh;

							modal.modal({

								remote: url

							}).on("hidden.bs.modal", function () {

								modal.remove();

							});

						} else {

							urp.alert("课程尚未填写教学日历，请完成后再试");

						}

					},

					error: function (xhr) {

						urp.alert("错误代码[" + xhr.readyState + "-" + xhr.status + "]:获取数据失败！");

					}

				});

				

			} else {//大纲



				

				$.ajax({

					url: "/student/courseSelect/calendarSemesterCurriculum/indexcheckSyllabus",

					method: "post",

					data: "kch=" + kch + "&lx=" + lx + "&jsh=" + jsh,

					dataType: "json",

					beforeSend: function () {

						index = layer.load(0, {

							shade: [0.2, "#000"] //0.1透明度的白色背景

						});

					},

					complete: function () {

						layer.close(index);

					},

					success: function (data) {

						if (data.data == "0") {

							var modal = urp.addModelHt("90%");

							var url = "/student/courseSelect/calendarSemesterCurriculum/syllabus_show?kch=" + kch + "&lx=" + lx;

							modal.modal({

								remote: url

							}).on("hidden.bs.modal", function () {

								modal.remove();

							});

						} else {

							urp.alert("课程尚未填写教学大纲，请完成后再试");

						}

					},

					error: function (xhr) {

						urp.alert("错误代码[" + xhr.readyState + "-" + xhr.status + "]:获取数据失败！");

					}

				});

				

			}

		}



		function toClickInfo(zxjxjhh, kch, kxh, jsh, lx, obj) {

			var index;

			if (lx == "rl") {//日历

				

				$.ajax({

					url: "/student/courseSelect/calendarSemesterCurriculum/indexcheckCanlendar",

					method: "post",

					data: "zxjxjhh=" + zxjxjhh + "&kch=" + kch + "&kxh=" + kxh,

					dataType: "json",

					beforeSend: function () {

						index = layer.load(0, {

							shade: [0.2, "#000"] //0.1透明度的白色背景

						});

					},

					complete: function () {

						layer.close(index);

					},

					success: function (data) {

						if (data.data == "0") {

							var modal = urp.addModelHt("90%");

							var url = "/student/courseSelect/calendarSemesterCurriculum/canlendar_show?zxjxjhh=" + zxjxjhh + "&kch=" + kch + "&kxh=" + kxh + "&jsh=" + jsh;

							modal.modal({

								remote: url

							}).on("hidden.bs.modal", function () {

								modal.remove();

							});

						} else {

							urp.alert("课程尚未填写教学日历，请完成后再试");

						}

					},

					error: function (xhr) {

						urp.alert("错误代码[" + xhr.readyState + "-" + xhr.status + "]:获取数据失败！");

					}

				});

				

			} else {//大纲

				

				$.ajax({

					url: "/student/courseSelect/calendarSemesterCurriculum/indexcheckSyllabus",

					method: "post",

					data: "kch=" + kch + "&lx=" + lx + "&jsh=" + jsh,

					dataType: "json",

					beforeSend: function () {

						index = layer.load(0, {

							shade: [0.2, "#000"] //0.1透明度的白色背景

						});

					},

					complete: function () {

						layer.close(index);

					},

					success: function (data) {

						if (data.data == "0") {

							var modal = urp.addModelHt("90%");

							var url = "/student/courseSelect/calendarSemesterCurriculum/syllabus_show?kch=" + kch + "&lx=" + lx;

							modal.modal({

								remote: url

							}).on("hidden.bs.modal", function () {

								modal.remove();

							});

						} else {

							urp.alert("课程尚未填写教学大纲，请完成后再试");

						}

					},

					error: function (xhr) {

						urp.alert("错误代码[" + xhr.readyState + "-" + xhr.status + "]:获取数据失败！");

					}

				});

				

			}

		}



		function dy() {

			$("#temp_title").remove();

			$("#temp_subtitle").remove();

			$("#h4_id1").hide();

			$("#h4_id2").hide();

			$("#infoTable").hide();

			$(".breadcrumb").hide();

			$("#rwskxxbg-course").hide();

			addDom();//打印之前添加标题

			$("div.class_div").addClass("printDiv");

			$("#courseTable").addClass("printDiv");

			$("#courseTable").css("width", $("#courseTable").width());

			$("#courseTable").removeClass("table");

			divBuild();

			if ($.isIE()) {

				window.print();

				back();

			} else {

				appendCourse();

				html2jspprint("mycoursetable", back);

			}





		}



		//将未安排时间地点的课程清单添加到打印页面

		function appendCourse() {

			var rwbgs = "<div style='margin-top:10px;' class='course'><label style='font-family:宋体;font-size:16px;'>授课类型变更后课程信息</label><table class='table table-striped table-bordered'><thead><tr>"

				+ "<td style='font-weight: bold;'>课程号</td><td style='font-weight: bold;'>课程名</td>"

				+ "<td style='font-weight: bold;'>课序号</td><td style='font-weight: bold;'>教师</td><td style='font-weight: bold;'>周次</td>"

				+ "<td style='font-weight: bold;'>星期</td><td style='font-weight: bold;'>节次</td>"

				+ "<td>变更类型</td><td>授课平台</td><td>课堂群号</td><td>课堂二维码</td></tr></thead><tbody>";

			var rwbgs_tab = "";

			if (rwbgList != null) {

				$.each(rwbgList, function (i, v) {

					rwbgs_tab += "<tr><td>" + (v[10] == null ? "" : v[10]) + "</td><td>" + (v[12] == null ? "" : v[12]) + "</td>"

						+ "<td>" + (v[11] == null ? "" : v[11]) + "</td><td>" + (v[13] == null ? "" : v[13]) + "</td><td>" + (v[3] == null ? "" : v[3]) + "</td>"

						+ "<td>" + (v[4] == null ? "" : v[4]) + "</td><td>" + (v[5] == null ? "" : v[5]) + "</td>"

						+ "<td>" + (v[6] == null ? "" : v[6]) + "</td><td>" + (v[7] == null ? "" : v[7]) + "</td>"

						+ "<td>" + (v[8] == null ? "" : v[8]) + "</td><td><img src='/student/courseSelect/calendarSemesterCurriculum/index/getPhoto/" + v[0] + "' style='height: 100px;'></img></td></tr>";

				});



			}

			if (rwbgs_tab != "") {

				rwbgs = rwbgs + rwbgs_tab + "</tbody></table></div>";

				$("#mycoursetable").append(rwbgs);

			}

			var htm = "<div style='margin-top:10px;' class='course'><label style='font-family:宋体;font-size:16px;'>未安排时间/地点课程清单</label><table id='cjmxb' class='table table-striped table-bordered table-hover'>";

			htm = htm + "<thead id='thead'>";

			htm = htm + "<tr align='center'>";

			htm = htm + "<th>课程号</th>";

			htm = htm + "<th>课序号</th>";

			htm = htm + "<th>课程名</th>";

			htm = htm + "<th>学分</th>";

			htm = htm + "<th>课程属性</th>";

			htm = htm + "<th>课程类别</th>";

			htm = htm + "<th>考试类型</th>";

			htm = htm + "<th>教师</th>";

			htm = htm + "<th>修读方式</th>";

			htm = htm + "<th>选课状态</th>";

			if ("100006" != "100036") {

				htm = htm + "<th>选课限制说明</th>";

			}

			htm = htm + "</tr>";

			htm = htm + "</thead>";

			htm = htm + "<tbody id='tbody'>";



			if (nosjddData != null) {

				for (var i = 0; i < nosjddData.length; i++) {

					htm += "<tr align='center'>";

					htm += "<td>" + nosjddData[i].kch + "</td>";

					htm += "<td>" + nosjddData[i].kxh + "</td>";

					htm += "<td>" + nosjddData[i].kcm + "</td>";

					htm += "<td>" + nosjddData[i].xf + "</td>";

					htm += "<td>" + nosjddData[i].kcsx + "</td>";

					htm += "<td>" + nosjddData[i].kclb + "</td>";

					htm += "<td>" + nosjddData[i].kslx + "</td>";

					htm += "<td>" + nosjddData[i].js + "</td>";

					htm += "<td>" + nosjddData[i].xdfs + "</td>";

					htm += "<td>" + nosjddData[i].xkzt + "</td>";

					if ("100006" != "100036") {

						htm += "<td>" + nosjddData[i].xkxz + "</td>";

					}

				}

			}

			htm = htm + "</tbody>";

			htm = htm + "</table>";

			htm = htm + "</div>";

			$("#mycoursetable").append(htm);

			

			let sy = "<div style='margin-top:10px;' class='course'><label style='font-family:宋体;font-size:16px;'>实验课安排</label>"+

			"<table class='table table-striped table-bordered'><thead><tr><td>课程号</td><td>课序号</td><td>课程名</td><td>实验项目</td>"+

			"<td>实验学时</td><td>分组号</td><td>实验室</td><td>实验时间</td><td>指导教师</td></tr></thead><tbody>";

			let sy_tab = "";

			if (experimentList != null) {

				$.each(experimentList, function (i, v) {

					sy_tab += "<tr>";

					sy_tab += "<td>" + (v[0] == null ? "" : v[0]) + "</td>";

					sy_tab += "<td>" + (v[1] == null ? "" : v[1]) + "</td>";

					sy_tab += "<td>" + (v[2] == null ? "" : v[2]) + "</td>";

					sy_tab += "<td>" + (v[3] == null ? "" : v[3]) + "</td>";

					sy_tab += "<td>" + (v[4] == null ? "" : v[4]) + "</td>";

					sy_tab += "<td>" + (v[5] == null ? "" : v[5]) + "</td>";

					sy_tab += "<td>" + (v[6] == null ? "" : v[6]) + "</td>";

					sy_tab += "<td>" + (v[7] == null ? "" : v[7]) + (v[8] == null ? "" : v[8]) + (v[9] == null ? "" : v[9]) + "</td>";

					sy_tab += "<td>" + (v[10] == null ? "" : v[10]) + "</td>";

					sy_tab += "</tr>";

				});

			}

			if (sy != "") {

				sy = sy + sy_tab + "</tbody></table></div>";

				$("#mycoursetable").append(sy);

			}

			

			

			let sx = "<div style='margin-top:10px;' class='course'><label style='font-family:宋体;font-size:16px;'>实习课安排</label>"+

			"<table class='table table-striped table-bordered'><thead><tr><td>课程号</td><td>课序号</td><td>课程名</td>"+

			"<td>实习安排（时间-实习地点-带队老师）</td></tr></thead><tbody>";

			let sx_tab = "";

			if (internshipList != null) {

				$.each(internshipList, function (i, v) {

					sx_tab += "<tr>";

					sx_tab += "<td>" + (v.kch == null ? "" : v.kch) + "</td>";

					sx_tab += "<td>" + (v.kxh == null ? "" : v.kxh) + "</td>";

					sx_tab += "<td>" + (v.kcm == null ? "" : v.kcm) + "</td>";

					sx_tab += "<td>" + (v.sxap == null ? "" : dealDh(v.sxap)) + "</td>";

					sx_tab += "</tr>";

				});

			}

			if (sx_tab != "") {

				sx = sx + sx_tab + "</tbody></table></div>";

				$("#mycoursetable").append(sx);

			}

		}



		function addDom() {

			var title_dy = "2026-2027学年秋学期学生课表";

			var subtitle_dy = "学院：土地与环境学院 专业：土地资源管理 学号：2024000000 姓名：党凯博 打印时间：2026-12-24";

			var titleStr = "<div align='center' id='temp_title' ><span style='font-size:28px;font-weight:bold;font-family: 宋体;'>" + title_dy + "</span></div>" + "<div style='margin-bottom:5px;' id='temp_subtitle'><span style='font-size:20px;font-weight:bold;font-family: 宋体;'>" + subtitle_dy + "</span></div>";

			$("#courseTable").before(titleStr);

		}



		//将因打印修改的页面恢复

		function back() {

			$("div.printDiv").removeClass("printDiv");

			$("#courseTable").removeClass("printDiv");

			$("#courseTable").addClass("table");

			$("#h4_id1").show();

			$("#h4_id2").show();

			$("#infoTable").show();

			$(".breadcrumb").show();

			//$("#other-course").hide();

			$("#rwskxxbg-course").show();



			$("#temp_title").remove();

			$("#temp_subtitle").remove();



			$(".course").remove();



			divBuild();

		}





		var classcodes = [];

		window.Import = {

			/*加载一批文件，_files:文件路径数组,可包括js,css,less文件,succes:加载成功回调函数*/

			LoadFileList: function (_files, succes) {

				var FileArray = [];

				if (typeof _files === "object") {

					FileArray = _files;

				} else {

					/*如果文件列表是字符串，则用,切分成数组*/

					if (typeof _files === "string") {

						FileArray = _files.split(",");

					}

				}

				if (FileArray != null && FileArray.length > 0) {

					var LoadedCount = 0;

					for (var i = 0; i < FileArray.length; i++) {

						loadFile(FileArray[i], function () {

							LoadedCount++;

							if (LoadedCount == FileArray.length) {

								succes();

							}

						})

					}

				}



				/*加载JS文件,url:文件路径,success:加载成功回调函数*/

				function loadFile(url, success) {

					if (!FileIsExt(classcodes, url)) {

						var ThisType = GetFileType(url);

						var fileObj = null;

						if (ThisType == ".js") {

							fileObj = document.createElement('script');

							fileObj.src = url;

						} else if (ThisType == ".css") {

							fileObj = document.createElement('link');

							fileObj.href = url;

							fileObj.type = "text/css";

							fileObj.rel = "stylesheet";

						} else if (ThisType == ".less") {

							fileObj = document.createElement('link');

							fileObj.href = url;

							fileObj.type = "text/css";

							fileObj.rel = "stylesheet/less";

						}

						success = success || function () {

						};

						fileObj.onload = fileObj.onreadystatechange = function () {

							if (!this.readyState || 'loaded' === this.readyState || 'complete' === this.readyState) {

								success();

								classcodes.push(url)

							}

						}

						document.getElementsByTagName('head')[0].appendChild(fileObj);

					} else {

						success();

					}

				}



				/*获取文件类型,后缀名，小写*/

				function GetFileType(url) {

					if (url != null && url.length > 0) {

						return url.substr(url.lastIndexOf(".")).toLowerCase();

					}

					return "";

				}



				/*文件是否已加载*/

				function FileIsExt(FileArray, _url) {

					if (FileArray != null && FileArray.length > 0) {

						var len = FileArray.length;

						for (var i = 0; i < len; i++) {

							if (FileArray[i] == _url) {

								return true;

							}

						}

					}

					return false;

				}

			}

		}





		function exportTableToPdf() {

			var FilesArray = ["/js/bluebird.js", "/js/tableExport/libs/pdfmake/vfs_fonts.js", "/js/tableExport/libs/pdfmake/pdfmake.min.js"];



			Import.LoadFileList(FilesArray, function () {

				$("#h4_id1").hide();

				$("#h4_id2").hide();

				$("#infoTable").hide();

				$(".breadcrumb").hide();

				$("div.class_div").addClass("printDiv");

				$("#courseTable").addClass("printDiv");

				$("#courseTable").css("width", $("#courseTable").width());

				$("#courseTable").removeClass("table");

				appendCourse();

				divBuild();

				var index = layer.load(0, {

					shade: [0.2, '#000'] //0.1透明度的白色背景

				});

				var shareContent = document.querySelector("#mycoursetable");

				var width = shareContent.offsetWidth;

				var height = shareContent.offsetHeight;

				var canvas = document.createElement("canvas");

				var scale = 2;



				canvas.width = width * scale;

				canvas.height = height * scale;

				canvas.getContext("2d").scale(scale, scale);

				var opts = {

					scale: scale,

					canvas: canvas,

					logging: true,

					width: width,

					height: height

				};



				html2canvas(shareContent, opts).then(function (canvas) {

					canvas.id = "mycanvas";

					var dataUrl = canvas.toDataURL();

					var dd = {

						pageSize: 'A4',

						content: [

							{text: '2026-2027学年秋学期学生课表', fontSize: 12, fontFamily: '宋体', alignment: 'center'},

							{text: '学院：土地与环境学院 专业：土地资源管理 学号：2024000000 姓名：党凯博 打印时间：2026-12-24', fontSize: 8, fontFamily: '宋体'},

							{image: dataUrl, width: 520, margin: [0, 10, 0, 0]}

						],

						defaultStyle: {

							font: 'simsun'

						}

					};

					pdfMake.fonts = {

						simsun: {

							normal: 'simsun.ttf',

							bold: 'simsun.ttf',

							italics: 'simsun.ttf',

							bolditalics: 'simsun.ttf'

						}

					};

					pdfMake.createPdf(dd).download("课程表.pdf");

					back();

					layer.close(index);

				});

			});





		}



		function downloadOutline(kch) {

			if (kch) {

				var url = "/student/courseSelect/thisSemesterCurriculum/dgrl/" + kch + "/downloadOutline";

				window.location = url;

			}

		}



		var internshipList = "";



		//实习安排信息查询

		function queryXxapinfo() {

			var xnxq = "";

			var flag = "";

			$.ajax({

				url: "/student/internship/sxbggl/findSxkb?xnxq=" + xnxq + "&flag=" + flag,

				type: 'GET',

				cache: false,

				success: function (data) {

					internshipList = data;

					createSxTable(data);



				},

				error: function (returndata) {

					urp.alert("查询实习信息失败！");

				}

			});

		}



		function createSxTable(data) {

			var tcont = "";

			$.each(data, function (i, v) {

				tcont += "<tr>";

				tcont += "<td>" + (v.kch == null ? "" : v.kch) + "</td>";

				tcont += "<td>" + (v.kxh == null ? "" : v.kxh) + "</td>";

				tcont += "<td>" + (v.kcm == null ? "" : v.kcm) + "</td>";

				tcont += "<td>" + (v.sxap == null ? "" : dealDh(v.sxap)) + "</td>";

				/*tcont += "<td>" + (v.zdjs == null ? "" : v.zdjs) + "</td>";*/

				tcont += "</tr>";

			});

			if (tcont == "") {

				var message = "<div class='alert alert-warning'>暂时未找到实习课安排<br></div>";

				$("#sxapInfo").html(message);

			} else {

				$("#xmtbody").html(tcont);

			}

		}



		function dealDh(sxap) {

			if (sxap != "" && sxap != null && sxap != undefined) {

				return sxap.replace(/,/g, '');

			} else {

				return "";

			}

		}



		var experimentList = "";



		//实验课

		function queryExperiment() {

			var xnxq = "";

			$.ajax({

				url: "/student/courseSelect/thisSemesterCurriculum/index/queryExperiment",

				type: 'post',

				cache: false,

				data: "zxjxjhh=" + xnxq,

				success: function (data) {

					experimentList = data.data;

					createExperimentTable(data.data);

				},

				error: function (xhr) {

					urp.alert("错误代码[" + xhr.readyState + "-" + xhr.status + "]:获取数据失败！");

				}

			});

		}



		function createExperimentTable(data) {

			var tcont = "";

			$.each(data, function (i, v) {

				tcont += "<tr>";

				tcont += "<td>" + (v[0] == null ? "" : v[0]) + "</td>";

				tcont += "<td>" + (v[1] == null ? "" : v[1]) + "</td>";

				tcont += "<td>" + (v[2] == null ? "" : v[2]) + "</td>";

				tcont += "<td>" + (v[3] == null ? "" : v[3]) + "</td>";

				tcont += "<td>" + (v[4] == null ? "" : v[4]) + "</td>";

				tcont += "<td>" + (v[5] == null ? "" : v[5]) + "</td>";

				tcont += "<td>" + (v[6] == null ? "" : v[6]) + "</td>";

				tcont += "<td>" + (v[7] == null ? "" : v[7]) + (v[8] == null ? "" : v[8]) + (v[9] == null ? "" : v[9]) + "</td>";

				tcont += "<td>" + (v[10] == null ? "" : v[10]) + "</td>";

				tcont += "</tr>";

			});

			if (tcont == "") {

				var message = "<div class='alert alert-warning'>暂时未找到实验课安排<br></div>";

				$("#experimentInfo").html(message);

			} else {

				$("#experimenttbody").html(tcont);

			}

		}





		





	