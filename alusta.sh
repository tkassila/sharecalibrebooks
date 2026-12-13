function pause(){
 read -s -n 1 -p "Press any key to continue . . ."
 echo ""
}

cd receivecalibrebooks
git init
git update
pause
cd ..
cd  sharercalibrebooks
git init
git update
pause
